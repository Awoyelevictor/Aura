package com.aura.aura_ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.aura.aura_ui.mcp.bridge.ProviderKeyStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** SONIVOX v1 client. Credentials are stored in the Android-Keystore encrypted key store. */
class SonivoxSpeechEngine(context: Context) {
    private val app = context.applicationContext
    private val keys = ProviderKeyStore(app)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val generation = AtomicInteger()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var active = false

    val isSecureStorageAvailable: Boolean get() = keys.isEncrypted
    val isConfigured: Boolean get() = apiKey() != null
    val speaking: Boolean get() = active

    fun saveApiKey(value: String): Boolean {
        val cleaned = value.trim()
        if (!cleaned.startsWith("svx_live_") || !keys.setKey(KEY_ID, cleaned)) return false
        // A replacement key may belong to another SONIVOX account; don't carry over a stale voice ID.
        prefs.edit().remove(KEY_VOICE_ID).remove(KEY_VOICE_NAME).apply()
        return true
    }

    fun apiKey(): String? = keys.getKey(KEY_ID)
    fun selectedVoiceId(): String? = prefs.getString(KEY_VOICE_ID, null)
    fun selectedVoiceName(): String? = prefs.getString(KEY_VOICE_NAME, null)

    fun selectVoice(id: String, name: String) {
        prefs.edit().putString(KEY_VOICE_ID, id).putString(KEY_VOICE_NAME, name).apply()
    }

    fun removeApiKey() {
        stop()
        keys.clearKey(KEY_ID)
        prefs.edit().remove(KEY_VOICE_ID).remove(KEY_VOICE_NAME).apply()
    }

    fun loadVoices(callback: (Result<List<VoiceProfile>>) -> Unit) {
        val key = apiKey()
        if (key == null) {
            callback(Result.failure(IllegalStateException("Add a SONIVOX API key first.")))
            return
        }
        worker.execute {
            val result = runCatching {
                val json = requestJson("GET", "/v1/voices", key, null)
                val array = json.optJSONArray("voices") ?: error("SONIVOX returned no voice list.")
                buildList {
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                        add(VoiceProfile(id, item.optString("name").ifBlank { "Voice" }))
                    }
                }
            }
            main.post { callback(result) }
        }
    }

    fun testConnection(callback: (Result<Int>) -> Unit) =
        loadVoices { result -> callback(result.map { it.size }) }

    /** Returns false only when no key exists; API failures invoke onFailure for caller fallback. */
    fun speak(text: String, onStart: () -> Unit, onComplete: (Boolean) -> Unit, onFailure: () -> Unit): Boolean {
        val key = apiKey() ?: return false
        if (text.isBlank()) {
            onComplete(true)
            return true
        }
        stop()
        val run = generation.incrementAndGet()
        active = true
        val segments = splitText(text)
        var index = 0
        var started = false

        fun next() {
            if (generation.get() != run) return
            if (index >= segments.size) {
                active = false
                releasePlayer()
                onComplete(true)
                return
            }
            val segment = segments[index++]
            worker.execute {
                val result = runCatching {
                    val body = JSONObject().put("text", segment).put("lang", "eng")
                    selectedVoiceId()?.let { body.put("voice_id", it) }
                    val audio = requestJson("POST", "/v1/speech", key, body).optString("audio_url")
                    audio.takeIf { it.startsWith("https://") } ?: error("SONIVOX returned no valid audio URL.")
                }
                if (generation.get() != run) return@execute
                main.post {
                    if (generation.get() != run) return@post
                    result.onSuccess { uri ->
                        playUrl(uri, run, {
                            if (!started) {
                                started = true
                                onStart()
                            }
                        }, { ok ->
                            if (ok) next() else {
                                active = false
                                releasePlayer()
                                if (started) onComplete(false) else onFailure()
                            }
                        })
                    }.onFailure {
                        Log.w(TAG, "Speech request failed (" + it.javaClass.simpleName + ")")
                        active = false
                        releasePlayer()
                        if (started) onComplete(false) else onFailure()
                    }
                }
            }
        }
        next()
        return true
    }

    fun stop() {
        generation.incrementAndGet()
        active = false
        releasePlayer()
    }

    private fun playUrl(uri: String, run: Int, onStarted: () -> Unit, onEnded: (Boolean) -> Unit) {
        releasePlayer()
        val media = MediaPlayer()
        player = media
        media.setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
        media.setOnPreparedListener {
            if (generation.get() == run) {
                onStarted()
                it.start()
            } else releasePlayer()
        }
        media.setOnCompletionListener {
            if (generation.get() == run) {
                releasePlayer()
                onEnded(true)
            }
        }
        media.setOnErrorListener { _, _, _ ->
            if (generation.get() == run) {
                releasePlayer()
                onEnded(false)
            }
            true
        }
        runCatching { media.setDataSource(uri); media.prepareAsync() }
            .onFailure { releasePlayer(); onEnded(false) }
    }

    private fun releasePlayer() {
        val old = player
        player = null
        runCatching { old?.setOnPreparedListener(null) }
        runCatching { old?.setOnCompletionListener(null) }
        runCatching { old?.setOnErrorListener(null) }
        runCatching { old?.stop() }
        runCatching { old?.release() }
    }

    private fun requestJson(method: String, path: String, key: String, body: JSONObject?): JSONObject {
        val connection = URL(BASE_URL + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 15_000
        connection.readTimeout = 100_000
        connection.setRequestProperty("Authorization", "Bearer " + key)
        connection.setRequestProperty("Accept", "application/json")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val detail = runCatching { JSONObject(raw).optString("detail") }.getOrNull()
                error(detail?.takeIf { it.isNotBlank() } ?: "SONIVOX request failed (" + status + ").")
            }
            return JSONObject(raw)
        } finally {
            connection.disconnect()
        }
    }

    private fun splitText(input: String): List<String> {
        var rest = input.trim()
        if (rest.length <= MAX_CHARS) return listOf(rest)
        val result = mutableListOf<String>()
        while (rest.length > MAX_CHARS) {
            val head = rest.substring(0, MAX_CHARS + 1)
            val boundary = listOf(". ", "? ", "! ", "; ", ", ", " ")
                .map { head.lastIndexOf(it) }.filter { it >= MAX_CHARS / 2 }.maxOrNull() ?: MAX_CHARS
            result += rest.substring(0, boundary).trim()
            rest = rest.substring(boundary).trim()
        }
        if (rest.isNotBlank()) result += rest
        return result
    }

    data class VoiceProfile(val id: String, val name: String)

    companion object {
        private const val TAG = "SonivoxSpeech"
        private const val BASE_URL = "https://sonivox.onrender.com"
        private const val PREFS = "aura_sonivox_settings"
        private const val KEY_ID = "sonivox_tts"
        private const val KEY_VOICE_ID = "voice_id"
        private const val KEY_VOICE_NAME = "voice_name"
        private const val MAX_CHARS = 1000
    }
}
