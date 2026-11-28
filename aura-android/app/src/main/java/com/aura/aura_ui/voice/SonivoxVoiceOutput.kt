package com.aura.aura_ui.voice

import android.content.Context
import com.aura.aura_ui.audio.SonivoxSpeechEngine

/**
 * Keeps the selected voice implementation as AURA's ears while routing its mouth through SONIVOX.
 * The wrapped LiveVoice never receives say(), so Gemini-generated audio remains behind its output
 * gate. If SONIVOX cannot start an utterance, the wrapped voice speaks it using its existing engine.
 */
class SonivoxVoiceOutput(
    context: Context,
    private val ears: VoiceIo,
    private val listener: VoiceIo.Listener,
    private val fallback: VoiceIo = ears,
) : VoiceIo {
    private val speech = SonivoxSpeechEngine(context)
    @Volatile private var sonivoxUtterance = false
    @Volatile private var fallbackUtterance = false
    @Volatile private var closed = false

    val usesLive: Boolean get() = ears is com.aura.aura_ui.voice.live.LiveVoice

    override suspend fun open(): Boolean {
        val opened = ears.open()
        if (fallback !== ears) runCatching { fallback.open() }
        return opened
    }
    override fun listen(on: Boolean) = ears.listen(on)
    override val listening: Boolean get() = ears.listening
    override val speaking: Boolean get() = speech.speaking || sonivoxUtterance || fallbackUtterance || ears.speaking

    override fun say(text: String) {
        if (closed || text.isBlank()) return
        stopSpeaking()
        val started = speech.speak(
            text = text,
            onStart = {
                sonivoxUtterance = true
                listener.onSpeaking(text)
            },
            onComplete = { completed ->
                if (sonivoxUtterance) {
                    sonivoxUtterance = false
                    listener.onSpoken(completed)
                }
            },
            onFailure = {
                if (!closed) {
                    sonivoxUtterance = false
                    fallbackUtterance = true
                    fallback.say(text)
                }
            },
        )
        if (!started) {
            fallbackUtterance = true
            fallback.say(text)
        }
    }

    override fun stopSpeaking() {
        if (speech.speaking || sonivoxUtterance) {
            sonivoxUtterance = false
            speech.stop()
            listener.onSpoken(false)
        }
        if (fallbackUtterance || fallback.speaking) {
            fallbackUtterance = false
            fallback.stopSpeaking()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        stopSpeaking()
        speech.stop()
        ears.close()
        if (fallback !== ears) fallback.close()
    }
}
