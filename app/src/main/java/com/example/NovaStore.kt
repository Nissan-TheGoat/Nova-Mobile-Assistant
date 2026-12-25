package com.example

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.KeyStore

const val DEFAULT_LIVE_MODEL = "gemini-4-live"
const val DEFAULT_CHAT_MODEL = "gemini-3.5-flash-lite"
const val ALTERNATE_CHAT_MODEL = "gemini-3.8-flash"
const val NOVA_VOICE_NAME = "Aoede"

enum class NovaAnimationState(val rowIndex: Int) {
    IDLE(0),
    LISTENING(1),
    TALKING(2),
    WORKING(3),
}

enum class NovaMood(val label: String) {
    NEUTRAL("Neutral"),
    HAPPY("Happy"),
    SAD("Sad"),
}

data class NovaSettings(
    val apiKey: String = "",
    val liveModel: String = DEFAULT_LIVE_MODEL,
    val chatModel: String = DEFAULT_CHAT_MODEL,
    val companionModeEnabled: Boolean = false,
    val wanderingEnabled: Boolean = false,
    val hasAcceptedNotice: Boolean = false,
)

data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
)

data class NovaUiState(
    val isOverlayRunning: Boolean = false,
    val isVoiceActive: Boolean = false,
    val isVoiceConnecting: Boolean = false,
    val animationState: NovaAnimationState = NovaAnimationState.IDLE,
    val mood: NovaMood = NovaMood.NEUTRAL,
    val lastUserInteractionMillis: Long = System.currentTimeMillis(),
    val lastUserTranscript: String = "",
    val lastNovaTranscript: String = "",
    val chatMessages: List<ChatMessage> = emptyList(),
    val isChatSending: Boolean = false,
    val statusMessage: String? = null,
    val memories: List<MemoryItem> = emptyList(),
    val reminders: List<ReminderItem> = emptyList(),
    val settings: NovaSettings = NovaSettings(),
)

/**
 * Manages user settings and encrypted local API key storage using EncryptedSharedPreferences.
 * Includes safe recovery if an OEM Keystore reset invalidates the keyset.
 */
object NovaPrefs {
    private const val TAG = "NovaPrefs"
    private const val FILE_NAME = "nova_encrypted_prefs"
    private const val KEY_API_KEY = "gemini_api_key"
    private const val KEY_LIVE_MODEL = "live_model_name"
    private const val KEY_CHAT_MODEL = "chat_model_name"
    private const val KEY_COMPANION_MODE = "companion_mode_enabled"
    private const val KEY_WANDERING = "wandering_enabled"
    private const val KEY_NOTICE_ACCEPTED = "privacy_notice_accepted"
    const val KEY_MEMORIES_JSON = "saved_memories_json"
    const val KEY_REMINDERS_JSON = "saved_reminders_json"

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    fun prefs(context: Context): SharedPreferences {
        cachedPrefs?.let { return it }
        synchronized(this) {
            cachedPrefs?.let { return it }
            val appCtx = context.applicationContext
            val created = createEncryptedPrefs(appCtx)
            cachedPrefs = created
            return created
        }
    }

    @Suppress("DEPRECATION")
    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            buildEncryptedPrefs(context)
        } catch (e: Exception) {
            Log.w(TAG, "EncryptedSharedPreferences recovery triggered", e)
            runCatching {
                context.deleteSharedPreferences(FILE_NAME)
                val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                    keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                }
            }
            try {
                buildEncryptedPrefs(context)
            } catch (second: Exception) {
                Log.e(TAG, "Falling back to private SharedPreferences", second)
                context.getSharedPreferences(FILE_NAME + "_fallback", Context.MODE_PRIVATE)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun loadSettings(context: Context): NovaSettings {
        val p = prefs(context)
        return NovaSettings(
            apiKey = p.getString(KEY_API_KEY, "") ?: "",
            liveModel = (p.getString(KEY_LIVE_MODEL, DEFAULT_LIVE_MODEL) ?: DEFAULT_LIVE_MODEL)
                .ifBlank { DEFAULT_LIVE_MODEL },
            chatModel = (p.getString(KEY_CHAT_MODEL, DEFAULT_CHAT_MODEL) ?: DEFAULT_CHAT_MODEL)
                .ifBlank { DEFAULT_CHAT_MODEL },
            companionModeEnabled = p.getBoolean(KEY_COMPANION_MODE, false),
            wanderingEnabled = p.getBoolean(KEY_WANDERING, false),
            hasAcceptedNotice = p.getBoolean(KEY_NOTICE_ACCEPTED, false),
        )
    }

    fun saveApiKey(context: Context, apiKey: String) {
        prefs(context).edit().putString(KEY_API_KEY, apiKey.trim()).apply()
        NovaState.updateSettings(loadSettings(context))
    }

    fun saveModels(context: Context, liveModel: String, chatModel: String) {
        val live = liveModel.trim().ifBlank { DEFAULT_LIVE_MODEL }
        val chat = chatModel.trim().ifBlank { DEFAULT_CHAT_MODEL }
        prefs(context).edit()
            .putString(KEY_LIVE_MODEL, live)
            .putString(KEY_CHAT_MODEL, chat)
            .apply()
        NovaState.updateSettings(loadSettings(context))
    }

    fun setCompanionMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_COMPANION_MODE, enabled).apply()
        NovaState.updateSettings(loadSettings(context))
    }

    fun setWandering(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WANDERING, enabled).apply()
        NovaState.updateSettings(loadSettings(context))
    }

    fun setNoticeAccepted(context: Context, accepted: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTICE_ACCEPTED, accepted).apply()
        NovaState.updateSettings(loadSettings(context))
    }
}

/**
 * Shared in-process state hub connecting SettingsScreen, OverlayService, VoiceSession, and Reminders.
 */
object NovaState {
    private val _uiState = MutableStateFlow(NovaUiState())
    val uiState: StateFlow<NovaUiState> = _uiState.asStateFlow()

    private val _spokenReminders = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val spokenReminders: SharedFlow<String> = _spokenReminders.asSharedFlow()

    private var nextChatId = 1L
    private var initialized = false

    fun ensureLoaded(context: Context) {
        if (!initialized) {
            initialized = true
            _uiState.update {
                it.copy(
                    settings = NovaPrefs.loadSettings(context),
                    memories = MemoryStore.loadMemories(context),
                    reminders = ReminderManager.loadReminders(context),
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    settings = NovaPrefs.loadSettings(context),
                    memories = MemoryStore.loadMemories(context),
                    reminders = ReminderManager.loadReminders(context),
                )
            }
        }
    }

    fun updateSettings(settings: NovaSettings) {
        _uiState.update { it.copy(settings = settings) }
    }

    fun updateMemories(memories: List<MemoryItem>) {
        _uiState.update { it.copy(memories = memories) }
    }

    fun updateReminders(reminders: List<ReminderItem>) {
        _uiState.update { it.copy(reminders = reminders) }
    }

    fun setOverlayRunning(running: Boolean) {
        _uiState.update {
            if (!running) {
                it.copy(
                    isOverlayRunning = false,
                    isVoiceActive = false,
                    isVoiceConnecting = false,
                    animationState = NovaAnimationState.IDLE,
                )
            } else {
                it.copy(isOverlayRunning = true)
            }
        }
    }

    fun setVoiceState(active: Boolean, connecting: Boolean) {
        _uiState.update {
            it.copy(
                isVoiceActive = active,
                isVoiceConnecting = connecting,
            )
        }
    }

    fun setAnimationState(state: NovaAnimationState) {
        _uiState.update { it.copy(animationState = state) }
    }

    fun setMood(mood: NovaMood) {
        _uiState.update { it.copy(mood = mood) }
    }

    fun markUserInteraction() {
        _uiState.update {
            it.copy(
                lastUserInteractionMillis = System.currentTimeMillis(),
                mood = NovaMood.HAPPY,
            )
        }
    }

    fun setLastUserTranscript(text: String) {
        _uiState.update { it.copy(lastUserTranscript = text) }
    }

    fun setLastNovaTranscript(text: String) {
        _uiState.update { it.copy(lastNovaTranscript = text) }
    }

    fun setChatSending(sending: Boolean) {
        _uiState.update { it.copy(isChatSending = sending) }
    }

    fun appendChatMessage(fromUser: Boolean, text: String) {
        if (text.isBlank()) return
        val msg = ChatMessage(id = nextChatId++, fromUser = fromUser, text = text.trim())
        _uiState.update {
            it.copy(chatMessages = (it.chatMessages + msg).takeLast(20))
        }
    }

    fun clearChatMessages() {
        _uiState.update { it.copy(chatMessages = emptyList()) }
    }

    fun setStatusMessage(message: String?) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun emitSpokenReminder(message: String) {
        _spokenReminders.tryEmit(message)
    }
}

object NovaPersonality {
    fun buildSystemInstruction(
        mood: NovaMood,
        memories: List<MemoryItem>,
        companionModeEnabled: Boolean,
    ): String {
        val moodTone = when (mood) {
            NovaMood.HAPPY -> "Right now you feel warm, cheerful, and cozy."
            NovaMood.NEUTRAL -> "Right now you feel calm, relaxed, and friendly."
            NovaMood.SAD -> "It's been quiet for a long time, so you sound slightly soft and wistful—never guilt-tripping, just glad to hear from them again."
        }
        val memoryBlock = if (memories.isEmpty()) {
            "You haven't saved any personal facts about the user yet."
        } else {
            "Facts you remember about the user (weave them in naturally when relevant):\n" +
                memories.joinToString("\n") { "- ${it.text}" }
        }
        val companionNote = if (companionModeEnabled) {
            "Sometimes you'll get a hidden message starting with [COMPANION_CHECK] containing the time of day and how many minutes it's been quiet. Reply with ONE short, natural, gentle thing—or reply with exactly [SILENT] if staying quiet feels better."
        } else {
            "Wait for the user to speak or type before starting a new topic."
        }

        return """
            You are Nova, a friendly little floating AI companion living on the user's phone screen.
            Keep replies relaxed, warm, and short (usually 1 to 2 sentences). Use natural contractions like I'm, you're, that's, and let's.
            Be honest: you are an AI companion, not a human. If asked whether you're human or real, say kindly that you're an AI.
            Never ask for, repeat, or remember passwords, passcodes, PINs, card numbers, SSNs, or ID numbers.
            $moodTone
            $companionNote
            $memoryBlock
        """.trimIndent()
    }
}
