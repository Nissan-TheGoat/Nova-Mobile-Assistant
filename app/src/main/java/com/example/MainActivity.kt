package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.NovaTheme

/**
 * Single normal Activity hosting Nova's warm lavender Settings screen.
 * Handles runtime permission launchers, overlay permission explanation dialog,
 * and summoning/dismissing OverlayService cleanly.
 */
class MainActivity : ComponentActivity() {

    private var permissionStatus by mutableStateOf(
        PermissionStatus(
            hasOverlay = false,
            hasMicrophone = false,
            hasNotifications = true,
            hasExactAlarms = true,
        ),
    )
    private var showOverlayExplanation by mutableStateOf(false)

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        refreshPermissions()
        NovaState.setStatusMessage(
            if (granted) "Microphone ready! Tap Nova anytime to talk."
            else "Microphone permission wasn't granted. You can still use typed chat.",
        )
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        refreshPermissions()
        if (!granted) {
            NovaState.setStatusMessage("Without notifications, reminders and the Stop control may be hidden.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        NovaState.ensureLoaded(this)
        ReminderManager.ensureChannel(this)
        refreshPermissions()

        setContent {
            NovaTheme {
                val uiState by NovaState.uiState.collectAsStateWithLifecycle()
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            NovaState.ensureLoaded(this@MainActivity)
                            refreshPermissions()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                SettingsScreen(
                    uiState = uiState,
                    permissions = permissionStatus,
                    onAcceptNotice = {
                        NovaPrefs.setNoticeAccepted(this, true)
                    },
                    onSaveApiKey = { key ->
                        NovaPrefs.saveApiKey(this, key)
                    },
                    onSaveModels = { live, chat ->
                        NovaPrefs.saveModels(this, live, chat)
                    },
                    onToggleCompanionMode = { enabled ->
                        NovaPrefs.setCompanionMode(this, enabled)
                    },
                    onToggleWandering = { enabled ->
                        NovaPrefs.setWandering(this, enabled)
                    },
                    onClearMemories = {
                        MemoryStore.clearAll(this)
                        NovaState.setStatusMessage("Cleared Nova's memory.")
                    },
                    onDeleteMemory = { id ->
                        MemoryStore.removeMemoryById(this, id)
                    },
                    onCancelReminder = { id ->
                        ReminderManager.cancelReminder(this, id)
                    },
                    onRequestOverlay = {
                        showOverlayExplanation = true
                    },
                    onRequestMicrophone = {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            refreshPermissions()
                        }
                    },
                    onRequestExactAlarms = {
                        openExactAlarmSettings()
                    },
                    onToggleOverlay = {
                        if (uiState.isOverlayRunning) {
                            stopOverlayService()
                        } else {
                            if (!Settings.canDrawOverlays(this)) {
                                showOverlayExplanation = true
                            } else {
                                startOverlayService()
                            }
                        }
                    },
                    onDismissStatus = {
                        NovaState.setStatusMessage(null)
                    },
                )

                if (showOverlayExplanation) {
                    AlertDialog(
                        onDismissRequest = { showOverlayExplanation = false },
                        title = { Text(stringResource(R.string.overlay_permission_title)) },
                        text = { Text(stringResource(R.string.overlay_permission_explain)) },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showOverlayExplanation = false
                                    openOverlaySettings()
                                },
                            ) {
                                Text("Open settings")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showOverlayExplanation = false }) {
                                Text("Not now")
                            }
                        },
                    )
                }
            }
        }
    }

    private fun refreshPermissions() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val hasNotifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        val hasExactAlarms = ReminderManager.canScheduleExactAlarms(this)

        permissionStatus = PermissionStatus(
            hasOverlay = hasOverlay,
            hasMicrophone = hasMic,
            hasNotifications = hasNotifications,
            hasExactAlarms = hasExactAlarms,
        )
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:$packageName"),
            )
            runCatching { startActivity(intent) }
        }
    }

    private fun startOverlayService() {
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopOverlayService() {
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_STOP
        }
        startService(intent)
    }
}
