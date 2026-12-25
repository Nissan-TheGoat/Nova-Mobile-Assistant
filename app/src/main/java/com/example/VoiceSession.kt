package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.random.Random

/**
 * Manages a live Gemini Voice session:
 * - 16 kHz mono 16-bit PCM microphone capture
 * - 24 kHz mono 16-bit PCM speaker playback with instant barge-in interruption
 * - Input/output transcription, memory & reminder handling
 * - Mood shift (Happy on user talk, Sad after 20 minutes of silence)
 * - Optional Companion mode quiet check-in cue every 60–150 seconds
 */
class VoiceSession(
    private val context: Context,
    private val geminiClient: GeminiClient,
    private val onStatusChanged: () -> Unit,
) {
    companion object {
        private const val TAG = "VoiceSession"
        private const val MIC_SAMPLE_RATE = 16_000
        private const val PLAYBACK_SAMPLE_RATE = 24_000
        private const val SILENCE_SAD_THRESHOLD_MS = 20L * 60L * 1000L
        private const val COMPANION_MIN_MS = 60_000L
        private const val COMPANION_MAX_MS = 150_000L
        private const val USER_SPEECH_RMS_THRESHOLD = 950
    }

    private var scope: CoroutineScope? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var audioTrack: AudioTrack? = null
    private var micJob: Job? = null
    private var playbackJob: Job? = null
    private var timerJob: Job? = null
    private var reminderJob: Job? = null

    private val playbackQueue = LinkedBlockingQueue<ByteArray>()

    @Volatile
    private var isRunning = false

    @Volatile
    private var isSetupReady = false

    @Volatile
    private var isModelSpeaking = false

    @Volatile
    private var lastActivityMillis = System.currentTimeMillis()

    @Volatile
    private var lastUserSpeechMillis = System.currentTimeMillis()

    private val inputTranscriptBuffer = StringBuilder()
    private val outputTranscriptBuffer = StringBuilder()
    private var lastProcessedUtterance = ""
    private var nextCompanionCheckAtMillis = 0L

    fun isActive(): Boolean = isRunning

    fun start() {
        if (isRunning) return
        val settings = NovaPrefs.loadSettings(context)
        if (settings.apiKey.isBlank()) {
            NovaState.setStatusMessage("Add your Gemini API key in Settings before talking.")
            return
        }
        if (!settings.hasAcceptedNotice) {
            NovaState.setStatusMessage("Review the privacy notice in Settings first.")
            return
        }

        isRunning = true
        isSetupReady = false
        isModelSpeaking = false
        val now = System.currentTimeMillis()
        lastActivityMillis = now
        lastUserSpeechMillis = now
        nextCompanionCheckAtMillis = now + randomCompanionDelayMs()
        inputTranscriptBuffer.clear()
        outputTranscriptBuffer.clear()
        lastProcessedUtterance = ""

        NovaState.setStatusMessage(null)
        NovaState.setVoiceState(active = true, connecting = true)
        NovaState.setAnimationState(NovaAnimationState.WORKING)
        onStatusChanged()

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        startPlaybackWorker(newScope)
        startTimers(newScope)
        startReminderListener(newScope)

        val systemInstruction = NovaPersonality.buildSystemInstruction(
            mood = NovaState.uiState.value.mood,
            memories = MemoryStore.loadMemories(context),
            companionModeEnabled = settings.companionModeEnabled,
        )

        geminiClient.connectLive(
            apiKey = settings.apiKey,
            modelName = settings.liveModel,
            systemInstruction = systemInstruction,
            voiceName = NOVA_VOICE_NAME,
            listener = object : LiveSocketListener {
                override fun onSetupComplete() {
                    if (!isRunning) return
                    isSetupReady = true
                    NovaState.setVoiceState(active = true, connecting = false)
                    NovaState.setAnimationState(NovaAnimationState.LISTENING)
                    onStatusChanged()
                    scope?.let { startMicCapture(it) }
                }

                override fun onAudioChunk(pcm24kBytes: ByteArray) {
                    if (!isRunning) return
                    isModelSpeaking = true
                    lastActivityMillis = System.currentTimeMillis()
                    NovaState.setAnimationState(NovaAnimationState.TALKING)
                    playbackQueue.offer(pcm24kBytes)
                }

                override fun onInputTranscription(text: String) {
                    if (!isRunning) return
                    val nowMs = System.currentTimeMillis()
                    lastActivityMillis = nowMs
                    lastUserSpeechMillis = nowMs
                    NovaState.markUserInteraction()
                    appendChunk(inputTranscriptBuffer, text)
                    val combined = inputTranscriptBuffer.toString().trim()
                    NovaState.setLastUserTranscript(combined)
                }

                override fun onOutputTranscription(text: String) {
                    if (!isRunning) return
                    if (text.contains("[SILENT]", ignoreCase = true)) return
                    lastActivityMillis = System.currentTimeMillis()
                    appendChunk(outputTranscriptBuffer, text)
                    val cleaned = outputTranscriptBuffer.toString()
                        .replace("[SILENT]", "", ignoreCase = true)
                        .trim()
                    if (cleaned.isNotEmpty()) {
                        NovaState.setLastNovaTranscript(cleaned)
                    }
                }

                override fun onInterrupted() {
                    if (!isRunning) return
                    interruptPlayback()
                    NovaState.setAnimationState(NovaAnimationState.LISTENING)
                }

                override fun onTurnComplete() {
                    if (!isRunning) return
                    isModelSpeaking = false
                    lastActivityMillis = System.currentTimeMillis()
                    nextCompanionCheckAtMillis = lastActivityMillis + randomCompanionDelayMs()

                    val userSaid = inputTranscriptBuffer.toString().trim()
                    if (userSaid.isNotEmpty() && userSaid != lastProcessedUtterance) {
                        lastProcessedUtterance = userSaid
                        handleUserUtteranceSideEffects(userSaid)
                    }
                    inputTranscriptBuffer.clear()
                    outputTranscriptBuffer.clear()
                    NovaState.setAnimationState(NovaAnimationState.LISTENING)
                }

                override fun onClosed(reason: String) {
                    if (isRunning) {
                        stop(statusMessage = null)
                    }
                }

                override fun onError(message: String) {
                    Log.e(TAG, "Voice error: $message")
                    stop(statusMessage = message)
                }
            },
        )
    }

    fun stop(statusMessage: String? = null) {
        if (!isRunning && scope == null) return
        isRunning = false
        isSetupReady = false
        isModelSpeaking = false

        geminiClient.closeLive()

        micJob?.cancel()
        micJob = null
        playbackJob?.cancel()
        playbackJob = null
        timerJob?.cancel()
        timerJob = null
        reminderJob?.cancel()
        reminderJob = null

        playbackQueue.clear()

        runCatching { echoCanceler?.release() }
        echoCanceler = null

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null

        scope?.cancel()
        scope = null

        NovaState.setVoiceState(active = false, connecting = false)
        NovaState.setAnimationState(NovaAnimationState.IDLE)
        if (statusMessage != null) {
            NovaState.setStatusMessage(statusMessage)
        }
        onStatusChanged()
    }

    private fun interruptPlayback() {
        isModelSpeaking = false
        playbackQueue.clear()
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(targetScope: CoroutineScope) {
        micJob?.cancel()
        micJob = targetScope.launch {
            val minBuffer = AudioRecord.getMinBufferSize(
                MIC_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(3200)

            val record = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    MIC_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer * 2,
                )
            }.getOrElse {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    MIC_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer * 2,
                )
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                stop("Couldn't access the microphone.")
                return@launch
            }

            audioRecord = record
            if (AcousticEchoCanceler.isAvailable()) {
                runCatching {
                    echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                        enabled = true
                    }
                }
            }

            val chunkSize = 1024 // 512 samples (~32ms at 16 kHz)
            val buffer = ByteArray(chunkSize)
            runCatching { record.startRecording() }
                .onFailure {
                    stop("Couldn't start microphone recording.")
                    return@launch
                }

            while (isActive && isRunning && isSetupReady) {
                val read = record.read(buffer, 0, buffer.size)
                if (read > 0) {
                    if (detectSpeechEnergy(buffer, read)) {
                        val now = System.currentTimeMillis()
                        lastActivityMillis = now
                        lastUserSpeechMillis = now
                        if (!isModelSpeaking) {
                            NovaState.setAnimationState(NovaAnimationState.LISTENING)
                        }
                        if (NovaState.uiState.value.mood != NovaMood.HAPPY) {
                            NovaState.markUserInteraction()
                        }
                    }
                    geminiClient.sendPcmAudio16k(buffer, read)
                } else {
                    delay(10)
                }
            }
        }
    }

    private fun startPlaybackWorker(targetScope: CoroutineScope) {
        playbackJob?.cancel()
        playbackJob = targetScope.launch {
            val minBuffer = AudioTrack.getMinBufferSize(
                PLAYBACK_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4800)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(PLAYBACK_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuffer * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack = track
            track.play()

            while (isActive && isRunning) {
                val chunk = playbackQueue.poll(120, TimeUnit.MILLISECONDS)
                if (chunk != null && isRunning) {
                    runCatching {
                        track.write(chunk, 0, chunk.size)
                    }
                } else if (playbackQueue.isEmpty() && isModelSpeaking) {
                    // Gently transition back when queue drains cleanly
                    if (System.currentTimeMillis() - lastActivityMillis > 900L) {
                        isModelSpeaking = false
                        if (isSetupReady) {
                            NovaState.setAnimationState(NovaAnimationState.LISTENING)
                        }
                    }
                }
            }
        }
    }

    private fun startTimers(targetScope: CoroutineScope) {
        timerJob?.cancel()
        timerJob = targetScope.launch {
            while (isActive && isRunning) {
                delay(10_000L)
                val now = System.currentTimeMillis()
                val silenceSinceUser = now - NovaState.uiState.value.lastUserInteractionMillis
                if (silenceSinceUser >= SILENCE_SAD_THRESHOLD_MS) {
                    NovaState.setMood(NovaMood.SAD)
                }

                val companionEnabled = NovaState.uiState.value.settings.companionModeEnabled
                val quietDuration = now - lastActivityMillis
                if (companionEnabled && isSetupReady && !isModelSpeaking && quietDuration >= COMPANION_MIN_MS && now >= nextCompanionCheckAtMillis) {
                    nextCompanionCheckAtMillis = now + randomCompanionDelayMs()
                    val minutesQuiet = (silenceSinceUser / 60_000L).coerceAtLeast(1L)
                    val timeLabel = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a"))
                    val hiddenCue = "[COMPANION_CHECK] Local time is $timeLabel. The user has been quiet for $minutesQuiet minutes. If it feels natural, say one short relaxed warm thing; otherwise reply with exactly [SILENT]."
                    geminiClient.sendClientTextTurn(hiddenCue)
                }
            }
        }
    }

    private fun startReminderListener(targetScope: CoroutineScope) {
        reminderJob?.cancel()
        reminderJob = targetScope.launch {
            NovaState.spokenReminders.collectLatest { message ->
                if (isRunning && isSetupReady) {
                    geminiClient.sendClientTextTurn(
                        "[REMINDER_DUE] Gently remind the user right now in one warm short sentence: $message"
                    )
                }
            }
        }
    }

    private fun handleUserUtteranceSideEffects(utterance: String) {
        ReminderManager.parseReminder(utterance)?.let { parsed ->
            ReminderManager.scheduleReminder(context, parsed.message, parsed.triggerAtMillis)
            NovaState.setStatusMessage("Reminder set for ${parsed.delayMinutes}m: ${parsed.message}")
        }
        when (val result = MemoryStore.processUserUtterance(context, utterance)) {
            is MemoryActionResult.Forgot -> {
                if (result.removedCount > 0) {
                    NovaState.setStatusMessage("Forgot ${result.removedCount} saved ${if (result.removedCount == 1) "fact" else "facts"}.")
                }
            }
            is MemoryActionResult.RejectedSensitive -> {
                NovaState.setStatusMessage(result.reason)
            }
            else -> Unit
        }
    }

    private fun detectSpeechEnergy(bytes: ByteArray, length: Int): Boolean {
        if (length < 2) return false
        var sum = 0L
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toInt()
            sum += abs(sample)
            samples++
            i += 2
        }
        return samples > 0 && (sum / samples) > USER_SPEECH_RMS_THRESHOLD
    }

    private fun appendChunk(builder: StringBuilder, text: String) {
        if (builder.isNotEmpty() && !builder.endsWith(" ") && !text.startsWith(" ")) {
            builder.append(' ')
        }
        builder.append(text.trim())
    }

    private fun randomCompanionDelayMs(): Long {
        return Random.nextLong(COMPANION_MIN_MS, COMPANION_MAX_MS + 1L)
    }
}
