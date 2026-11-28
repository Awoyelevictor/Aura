package com.aura.aura_ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.aura.aura_ui.voice.PiperSpeaker
import com.aura.aura_ui.voice.LocalVoices
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * AURA's single ordinary speech entry point. SONIVOX is preferred when configured; local Piper
 * and Android TextToSpeech remain the automatic offline / service fallback chain.
 */
class AuraTTSManager(context: Context) {
    private val appContext = context.applicationContext
    private val TAG = "AuraTTSManager"
    private val sonivox = SonivoxSpeechEngine(appContext)
    private var tts: TextToSpeech? = null
    private var isReady = false
    private val pendingCallbacks = ConcurrentHashMap<String, () -> Unit>()

    private data class VoiceProfile(val locale: Locale, val gender: String, val index: Int)

    private val voiceProfiles = mapOf(
        "en-US-AriaNeural" to VoiceProfile(Locale.US, "female", 0),
        "en-US-JennyNeural" to VoiceProfile(Locale.US, "female", 1),
        "en-US-GuyNeural" to VoiceProfile(Locale.US, "male", 0),
        "en-US-ChristopherNeural" to VoiceProfile(Locale.US, "male", 1),
        "en-GB-SoniaNeural" to VoiceProfile(Locale("en", "GB"), "female", 0),
        "en-GB-RyanNeural" to VoiceProfile(Locale("en", "GB"), "male", 0),
    )

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isReady = true
                applyAudioRouting()
                Log.i(TAG, "System TTS ready — " + (tts?.voices?.size ?: 0) + " voices available")
            } else Log.e(TAG, "TTS init failed: status=" + status)
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) = fireCallback(utteranceId)
            @Deprecated("Deprecated in API level 21")
            override fun onError(utteranceId: String) = fireCallback(utteranceId)
        })
    }

    fun speak(
        text: String,
        voiceId: String,
        cache: Boolean = false,
        onStart: () -> Unit = {},
        onComplete: (() -> Unit)? = null,
    ) {
        stop()
        com.aura.aura_ui.services.AgentStatusRegistry.setSpoken(text)
        // The API key is optional. Without one this returns false and the existing offline path runs.
        if (sonivox.speak(text, onStart, { onComplete?.invoke() }, {
                speakFallback(text, voiceId, cache, onStart, onComplete)
            })) return
        speakFallback(text, voiceId, cache, onStart, onComplete)
    }

    /** Explicit preview of the selected on-device fallback voice; does not call SONIVOX. */
    fun speakOnDevice(
        text: String,
        voiceId: String,
        cache: Boolean = false,
        onStart: () -> Unit = {},
        onComplete: (() -> Unit)? = null,
    ) {
        stop()
        com.aura.aura_ui.services.AgentStatusRegistry.setSpoken(text)
        speakFallback(text, voiceId, cache, onStart, onComplete)
    }

    private fun speakFallback(
        text: String,
        voiceId: String,
        cache: Boolean,
        onStart: () -> Unit,
        onComplete: (() -> Unit)?,
    ) {
        tts?.stop()
        val voice = LocalVoices.byId(voiceId)
        if (PiperSpeaker.speak(appContext, text, voice, cache, onStart = onStart, onDone = {
                onComplete?.invoke()
            })) return

        onStart()
        if (!isReady || tts == null) {
            Log.w(TAG, "TTS not ready, skipping utterance")
            onComplete?.invoke()
            return
        }
        tts!!.stop()
        applyVoice(voiceId)
        val utteranceId = UUID.randomUUID().toString()
        if (onComplete != null) pendingCallbacks[utteranceId] = onComplete
        tts!!.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun applyAudioRouting() {
        tts?.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
    }

    fun stop() {
        sonivox.stop()
        PiperSpeaker.stop()
        tts?.stop()
        pendingCallbacks.clear()
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }

    private fun applyVoice(voiceId: String) {
        val profile = voiceProfiles[voiceId] ?: VoiceProfile(Locale.US, "female", 0)
        val allVoices = tts?.voices
        if (allVoices.isNullOrEmpty()) {
            tts?.language = profile.locale
            return
        }
        val candidates = allVoices.filter { v ->
            v.locale.language == profile.locale.language &&
                v.locale.country == profile.locale.country &&
                !v.isNetworkConnectionRequired && v.quality >= Voice.QUALITY_HIGH
        }.sortedByDescending { it.quality }
        val genderMatches = candidates.filter { v ->
            val name = v.name.lowercase()
            if (profile.gender == "female") name.contains("female") || name.contains("#f") || name.contains("-f-")
            else (name.contains("male") && !name.contains("female")) || name.contains("#m") || name.contains("-m-")
        }
        val pool = genderMatches.ifEmpty { candidates }
        val chosen = pool.getOrElse(profile.index) { pool.firstOrNull() }
        if (chosen != null) {
            tts?.voice = chosen
            Log.d(TAG, "Voice: " + chosen.name + " quality=" + chosen.quality + " for " + voiceId)
        } else {
            tts?.language = profile.locale
            Log.d(TAG, "Locale fallback: " + profile.locale + " for " + voiceId)
        }
    }

    private fun fireCallback(utteranceId: String) {
        pendingCallbacks.remove(utteranceId)?.invoke()
    }
}
