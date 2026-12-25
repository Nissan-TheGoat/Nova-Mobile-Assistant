package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.ui.theme.NovaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Foreground service hosting Nova's floating WindowManager overlay (TYPE_APPLICATION_OVERLAY),
 * draggable chibi character, optional slow wandering, expandable typed chat pill, and voice session.
 *
 * Uses two-stage FGS typing on Android 14+: starts as specialUse so the overlay can appear before
 * mic permission is requested, and promotes to specialUse|microphone only when voice starts.
 */
class OverlayService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    companion object {
        const val ACTION_START = "com.example.action.OVERLAY_START"
        const val ACTION_STOP = "com.example.action.OVERLAY_STOP"
        const val ACTION_START_VOICE = "com.example.action.VOICE_START"
        const val ACTION_STOP_VOICE = "com.example.action.VOICE_STOP"
        private const val CHANNEL_ID = "nova_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val SILENCE_SAD_CHECK_MS = 30_000L
        private const val SILENCE_SAD_THRESHOLD_MS = 20L * 60L * 1000L
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val geminiClient = GeminiClient()
    private lateinit var voiceSession: VoiceSession
    private lateinit var windowManager: WindowManager

    private var overlayView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var wanderJob: Job? = null
    private var idleMoodJob: Job? = null

    private var isDragging = false
    private var isChatExpanded = mutableStateOf(false)
    private var wanderVx = 1.1f
    private var wanderVy = 0.6f

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        NovaState.ensureLoaded(this)
        ensureNotificationChannel()

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        voiceSession = VoiceSession(this, geminiClient) {
            updateForegroundNotification(voiceActive = voiceSession.isActive())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NovaState.ensureLoaded(this)
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                return START_NOT_STICKY
            }
            ACTION_START_VOICE -> {
                ensureOverlayAttached()
                startVoiceIfAllowed()
                return START_STICKY
            }
            ACTION_STOP_VOICE -> {
                voiceSession.stop()
                updateForegroundNotification(voiceActive = false)
                return START_STICKY
            }
            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    NovaState.setStatusMessage("Allow Display over other apps to summon Nova.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithType(includeMic = false)
                ensureOverlayAttached()
                startWanderLoop()
                startIdleMoodLoop()
                NovaState.setOverlayRunning(true)
                return START_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        voiceSession.stop()
        wanderJob?.cancel()
        idleMoodJob?.cancel()
        removeOverlay()
        NovaState.setOverlayRunning(false)
        serviceScope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        super.onDestroy()
    }

    private fun stopEverything() {
        voiceSession.stop()
        removeOverlay()
        NovaState.setOverlayRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startVoiceIfAllowed() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            launchMicPermissionPrompt()
            return
        }
        val settings = NovaPrefs.loadSettings(this)
        if (!settings.hasAcceptedNotice) {
            NovaState.setStatusMessage("Accept the first-run privacy notice in Nova settings first.")
            openSettingsApp()
            return
        }
        if (settings.apiKey.isBlank()) {
            NovaState.setStatusMessage("Add your Gemini API key in Nova settings first.")
            openSettingsApp()
            return
        }

        startForegroundWithType(includeMic = true)
        voiceSession.start()
        updateForegroundNotification(voiceActive = voiceSession.isActive())
    }

    private fun onCharacterTapped() {
        if (voiceSession.isActive()) {
            voiceSession.stop()
            updateForegroundNotification(voiceActive = false)
        } else {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                launchMicPermissionPrompt()
            } else {
                startVoiceIfAllowed()
            }
        }
    }

    private fun launchMicPermissionPrompt() {
        val intent = Intent(this, MicPermissionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
    }

    private fun openSettingsApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun ensureOverlayAttached() {
        if (overlayView != null) return
        if (!Settings.canDrawOverlays(this)) return

        lifecycleRegistry.currentState = Lifecycle.State.RESUMED

        val dm = resources.displayMetrics
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (dm.widthPixels - dpToPx(132)).coerceAtLeast(16)
            y = (dm.heightPixels * 0.35f).toInt()
        }

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@OverlayService)
            setViewTreeViewModelStoreOwner(this@OverlayService)
            setViewTreeSavedStateRegistryOwner(this@OverlayService)
            setContent {
                val state by NovaState.uiState.collectAsStateWithLifecycle()
                val chatOpen by isChatExpanded
                NovaTheme {
                    FloatingNovaOverlay(
                        state = state,
                        chatExpanded = chatOpen,
                        onTapCharacter = { onCharacterTapped() },
                        onToggleChat = { toggleChatPanel(!chatOpen) },
                        onSendChat = { sendTypedChat(it) },
                        onDragStart = { isDragging = true },
                        onDragEnd = { isDragging = false },
                        onDragBy = { dx, dy -> moveOverlayBy(dx, dy) },
                    )
                }
            }
        }

        overlayView = view
        layoutParams = params
        runCatching { windowManager.addView(view, params) }
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayView = null
        layoutParams = null
    }

    private fun toggleChatPanel(expand: Boolean) {
        isChatExpanded.value = expand
        val view = overlayView ?: return
        val params = layoutParams ?: return
        params.flags = if (expand) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        clampOverlayPosition(params, view)
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun moveOverlayBy(dx: Float, dy: Float) {
        val view = overlayView ?: return
        val params = layoutParams ?: return
        params.x += dx.roundToInt()
        params.y += dy.roundToInt()
        clampOverlayPosition(params, view)
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun clampOverlayPosition(params: WindowManager.LayoutParams, view: ComposeView) {
        val dm = resources.displayMetrics
        val viewW = if (view.width > 0) view.width else dpToPx(120)
        val viewH = if (view.height > 0) view.height else dpToPx(130)
        val minX = dpToPx(6)
        val maxX = (dm.widthPixels - viewW - dpToPx(6)).coerceAtLeast(minX)
        val minY = dpToPx(32)
        val maxY = (dm.heightPixels - viewH - dpToPx(56)).coerceAtLeast(minY)
        params.x = params.x.coerceIn(minX, maxX)
        params.y = params.y.coerceIn(minY, maxY)
    }

    private fun startWanderLoop() {
        wanderJob?.cancel()
        wanderJob = serviceScope.launch {
            while (isActive) {
                delay(42L)
                val state = NovaState.uiState.value
                val view = overlayView ?: continue
                val params = layoutParams ?: continue
                if (state.settings.wanderingEnabled && !isDragging && !isChatExpanded.value && state.animationState == NovaAnimationState.IDLE) {
                    val dm = resources.displayMetrics
                    val viewW = if (view.width > 0) view.width else dpToPx(120)
                    val viewH = if (view.height > 0) view.height else dpToPx(130)
                    val minX = dpToPx(8)
                    val maxX = (dm.widthPixels - viewW - dpToPx(8)).coerceAtLeast(minX)
                    val minY = dpToPx(44)
                    val maxY = (dm.heightPixels - viewH - dpToPx(72)).coerceAtLeast(minY)

                    val nextX = params.x + wanderVx
                    val nextY = params.y + wanderVy
                    if (nextX <= minX || nextX >= maxX) {
                        wanderVx = -wanderVx
                    }
                    if (nextY <= minY || nextY >= maxY) {
                        wanderVy = -wanderVy + Random.nextFloat() * 0.2f - 0.1f
                        wanderVy = wanderVy.coerceIn(-1.2f, 1.2f)
                    }
                    params.x = nextX.roundToInt().coerceIn(minX, maxX)
                    params.y = nextY.roundToInt().coerceIn(minY, maxY)
                    runCatching { windowManager.updateViewLayout(view, params) }
                }
            }
        }
    }

    private fun startIdleMoodLoop() {
        idleMoodJob?.cancel()
        idleMoodJob = serviceScope.launch {
            while (isActive) {
                delay(SILENCE_SAD_CHECK_MS)
                val state = NovaState.uiState.value
                if (System.currentTimeMillis() - state.lastUserInteractionMillis >= SILENCE_SAD_THRESHOLD_MS) {
                    NovaState.setMood(NovaMood.SAD)
                }
            }
        }
    }

    private fun sendTypedChat(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        NovaState.markUserInteraction()
        NovaState.appendChatMessage(fromUser = true, text = text)

        // Check reminders & memories immediately
        val parsedReminder = ReminderManager.parseReminder(text)
        if (parsedReminder != null) {
            ReminderManager.scheduleReminder(this, parsedReminder.message, parsedReminder.triggerAtMillis)
            NovaState.appendChatMessage(
                fromUser = false,
                text = "Got it! I'll remind you in ${parsedReminder.delayMinutes} min to ${parsedReminder.message.lowercase()}.",
            )
            return
        }

        val memoryOutcome = MemoryStore.processUserUtterance(this, text)
        if (memoryOutcome is MemoryActionResult.Forgot) {
            val reply = if (memoryOutcome.removedCount > 0) {
                "Okay, I forgot ${memoryOutcome.removedCount} saved ${if (memoryOutcome.removedCount == 1) "thing" else "things"} about that."
            } else {
                "I didn't find anything matching that in my memory."
            }
            NovaState.appendChatMessage(fromUser = false, text = reply)
            return
        }
        if (memoryOutcome is MemoryActionResult.RejectedSensitive) {
            NovaState.appendChatMessage(fromUser = false, text = memoryOutcome.reason)
            return
        }

        val settings = NovaPrefs.loadSettings(this)
        if (settings.apiKey.isBlank()) {
            NovaState.appendChatMessage(fromUser = false, text = "Add your Gemini API key in Settings first so I can reply.")
            return
        }

        NovaState.setChatSending(true)
        NovaState.setAnimationState(NovaAnimationState.WORKING)
        val systemInstruction = NovaPersonality.buildSystemInstruction(
            mood = NovaState.uiState.value.mood,
            memories = MemoryStore.loadMemories(this),
            companionModeEnabled = settings.companionModeEnabled,
        )
        val historySnapshot = NovaState.uiState.value.chatMessages.dropLast(1)

        serviceScope.launch {
            val result = geminiClient.generateChatReply(
                apiKey = settings.apiKey,
                modelName = settings.chatModel,
                systemInstruction = systemInstruction,
                history = historySnapshot,
                userPrompt = text,
            )
            NovaState.setChatSending(false)
            result.onSuccess { reply ->
                NovaState.setAnimationState(NovaAnimationState.TALKING)
                NovaState.appendChatMessage(fromUser = false, text = reply)
                delay(1800)
                if (!voiceSession.isActive()) {
                    NovaState.setAnimationState(NovaAnimationState.IDLE)
                }
            }.onFailure { err ->
                NovaState.setAnimationState(if (voiceSession.isActive()) NovaAnimationState.LISTENING else NovaAnimationState.IDLE)
                NovaState.appendChatMessage(fromUser = false, text = err.message ?: "Hmm, couldn't reach Gemini right now.")
            }
        }
    }

    private fun startForegroundWithType(includeMic: Boolean) {
        val notification = buildNotification(voiceActive = includeMic)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            val fgsType = if (includeMic && hasMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIFICATION_ID, notification, fgsType)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (includeMic && hasMic) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateForegroundNotification(voiceActive: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(voiceActive))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForegroundWithType(includeMic = voiceActive)
        }
    }

    private fun buildNotification(voiceActive: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = getString(
            if (voiceActive) R.string.overlay_notification_text_voice
            else R.string.overlay_notification_text_idle,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.overlay_notification_action_stop), stopIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.overlay_notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()
}

@Composable
private fun FloatingNovaOverlay(
    state: NovaUiState,
    chatExpanded: Boolean,
    onTapCharacter: () -> Unit,
    onToggleChat: () -> Unit,
    onSendChat: (String) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragBy: (Float, Float) -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.End,
        modifier = Modifier.padding(4.dp),
    ) {
        AnimatedVisibility(
            visible = chatExpanded,
            enter = fadeIn(spring()) + expandVertically(spring()),
            exit = fadeOut(spring()) + shrinkVertically(spring()),
        ) {
            OverlayQuickChatPanel(
                messages = state.chatMessages,
                isSending = state.isChatSending,
                onSend = onSendChat,
                onClose = onToggleChat,
            )
        }

        if (chatExpanded) {
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Small status caption when voice is active and hearing/speaking
        AnimatedVisibility(
            visible = state.isVoiceActive && !chatExpanded && (state.lastNovaTranscript.isNotBlank() || state.isVoiceConnecting),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 3.dp,
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .width(210.dp),
            ) {
                Text(
                    text = if (state.isVoiceConnecting) "Connecting to Nova…" else state.lastNovaTranscript,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Compact chat expand button (48dp touch target)
            Surface(
                onClick = onToggleChat,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("overlay_chat_toggle_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (chatExpanded) Icons.Default.Close else Icons.Default.ChatBubbleOutline,
                        contentDescription = stringResource(if (chatExpanded) R.string.cd_close_chat else R.string.cd_toggle_chat),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Draggable & tappable chibi character
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .testTag("overlay_nova_character")
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { onTapCharacter() })
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDragBy(dragAmount.x, dragAmount.y)
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                CharacterView(
                    animationState = state.animationState,
                    mood = state.mood,
                    modifier = Modifier.size(104.dp),
                    contentDescriptionText = stringResource(R.string.cd_nova_character),
                )

                // Tiny mic badge showing active voice status
                Surface(
                    shape = CircleShape,
                    color = if (state.isVoiceActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    },
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isVoiceActive) Icons.Default.Mic else Icons.Default.MicOff,
                            contentDescription = null,
                            tint = if (state.isVoiceActive) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayQuickChatPanel(
    messages: List<ChatMessage>,
    isSending: Boolean,
    onSend: (String) -> Unit,
    onClose: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 10.dp,
        modifier = Modifier
            .width(268.dp)
            .shadow(10.dp, RoundedCornerShape(22.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Chat with Nova",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("overlay_chat_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_close_chat),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (messages.isEmpty()) {
                Text(
                    text = "Say hi, share a safe fact, or ask me to remind you in a few minutes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                        .padding(vertical = 4.dp),
                ) {
                    items(messages, key = { it.id }) { msg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start,
                        ) {
                            Box(
                                modifier = Modifier
                                    .background(
                                        color = if (msg.fromUser) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (msg.fromUser) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = {
                        Text("Message Nova…", style = MaterialTheme.typography.bodyMedium)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (draft.isNotBlank() && !isSending) {
                                onSend(draft)
                                draft = ""
                            }
                        },
                    ),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("overlay_chat_input"),
                )

                IconButton(
                    onClick = {
                        if (draft.isNotBlank() && !isSending) {
                            onSend(draft)
                            draft = ""
                        }
                    },
                    enabled = draft.isNotBlank() && !isSending,
                    modifier = Modifier.testTag("overlay_chat_send_button"),
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.cd_send_message),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
