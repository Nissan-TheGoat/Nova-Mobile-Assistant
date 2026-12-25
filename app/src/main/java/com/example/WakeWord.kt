package com.example

import ai.picovoice.porcupine.Porcupine
import ai.picovoice.porcupine.PorcupineException
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Picovoice Porcupine wake-word engine listening for custom keyword "Nova"
 * (placed at app/src/main/assets/nova_en_android.ppn).
 * Stays cleanly disabled when no Picovoice access key is entered.
 */
class WakeWord(
    private val context: Context,
    private val onWakeDetected: () -> Unit,
    private val onStatusError: (String) -> Unit,
) {
    companion object {
        private const val TAG = "NovaWakeWord"
        const val CUSTOM_KEYWORD_ASSET = "nova_en_android.ppn"
    }

    private var scope: CoroutineScope? = null
    private var listenJob: Job? = null
    private var porcupine: Porcupine? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var running = false

    fun isRunning(): Boolean = running

    fun hasCustomKeywordAsset(): Boolean {
        return runCatching {
            context.assets.open(CUSTOM_KEYWORD_ASSET).use { true }
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun start(accessKey: String) {
        val trimmedKey = accessKey.trim()
        if (trimmedKey.isEmpty()) {
            stop()
            return
        }
        if (running) return

        if (!hasCustomKeywordAsset()) {
            onStatusError("Add your custom 'Nova' wake-word file at app/src/main/assets/$CUSTOM_KEYWORD_ASSET to enable Porcupine.")
            return
        }

        val engine = try {
            Porcupine.Builder()
                .setAccessKey(trimmedKey)
                .setKeywordPath(CUSTOM_KEYWORD_ASSET)
                .build(context)
        } catch (e: PorcupineException) {
            Log.e(TAG, "Porcupine init failed", e)
            onStatusError("Picovoice couldn't start: ${e.message ?: "check your access key"}")
            return
        }

        porcupine = engine
        val sampleRate = engine.sampleRate
        val frameLength = engine.frameLength
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(frameLength * 4)

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes,
            )
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord creation failed", e)
            engine.delete()
            porcupine = null
            onStatusError("Couldn't open microphone for wake word.")
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            engine.delete()
            porcupine = null
            onStatusError("Microphone isn't ready for wake word.")
            return
        }

        audioRecord = record
        running = true
        NovaState.setWakeWordListening(true)

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        listenJob = newScope.launch {
            val frame = ShortArray(frameLength)
            try {
                record.startRecording()
                while (isActive && running) {
                    val read = record.read(frame, 0, frameLength)
                    if (read == frameLength) {
                        val keywordIndex = engine.process(frame)
                        if (keywordIndex >= 0) {
                            playWakeChime()
                            onWakeDetected()
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Wake-word loop stopped", e)
            } finally {
                if (running) {
                    stop()
                }
            }
        }
    }

    fun stop() {
        running = false
        NovaState.setWakeWordListening(false)
        listenJob?.cancel()
        listenJob = null
        scope?.cancel()
        scope = null

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        runCatching { porcupine?.delete() }
        porcupine = null
    }

    private fun playWakeChime() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 130)
            Thread.sleep(150)
            tone.release()
        }
    }
}
