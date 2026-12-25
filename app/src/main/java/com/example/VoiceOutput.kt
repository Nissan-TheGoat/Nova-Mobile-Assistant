package com.example

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

class VoiceOutput(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
) {
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            if (ready) {
                tts?.language = Locale.US
                tts?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            onSpeakingChanged(true)
                        }

                        override fun onDone(utteranceId: String?) {
                            onSpeakingChanged(false)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onSpeakingChanged(false)
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            onSpeakingChanged(false)
                        }
                    },
                )
            }
        }
    }

    fun speak(text: String, mood: NovaMood) {
        val clean = text.trim()
        if (clean.isEmpty() || !ready) return
        val engine = tts ?: return

        // Mood shifts only her tone gently
        when (mood) {
            NovaMood.HAPPY -> {
                engine.setPitch(1.08f)
                engine.setSpeechRate(1.03f)
            }
            NovaMood.NEUTRAL -> {
                engine.setPitch(1.0f)
                engine.setSpeechRate(0.98f)
            }
            NovaMood.SAD -> {
                engine.setPitch(0.90f)
                engine.setSpeechRate(0.91f)
            }
        }

        val id = "nova_${UUID.randomUUID()}"
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stop() {
        runCatching { tts?.stop() }
        onSpeakingChanged(false)
    }

    fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }
}
