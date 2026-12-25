package com.example

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NovaRoseContainer
import com.example.ui.theme.NovaSkyContainer
import com.example.ui.theme.NovaSuccess
import com.example.ui.theme.NovaSuccessContainer
import com.example.ui.theme.NovaVioletContainer
import com.example.ui.theme.NovaVioletPrimary
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

data class PermissionStatus(
    val hasOverlay: Boolean,
    val hasAccessibility: Boolean,
    val hasMicrophone: Boolean,
    val hasNotifications: Boolean,
    val hasScreenCapture: Boolean,
    val hasExactAlarms: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: NovaUiState,
    permissions: PermissionStatus,
    onAcceptNotice: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onSavePicovoiceKey: (String) -> Unit,
    onSelectChatModel: (String) -> Unit,
    onToggleLiveVoice: (Boolean) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleCompanionMode: (Boolean) -> Unit,
    onToggleWandering: (Boolean) -> Unit,
    onClearMemories: () -> Unit,
    onDeleteMemory: (String) -> Unit,
    onCancelReminder: (Int) -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestMicrophone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onRequestExactAlarms: () -> Unit,
    onToggleOverlay: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    var apiKeyDraft by remember(uiState.settings.apiKey) { mutableStateOf(uiState.settings.apiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var keySavedHint by remember { mutableStateOf(false) }

    var picoKeyDraft by remember(uiState.settings.picovoiceKey) { mutableStateOf(uiState.settings.picovoiceKey) }
    var showPicoKey by remember { mutableStateOf(false) }
    var picoSavedHint by remember { mutableStateOf(false) }

    var modelMenuExpanded by remember { mutableStateOf(false) }
    var showNoticeDialog by remember { mutableStateOf(false) }
    var showClearMemoryDialog by remember { mutableStateOf(false) }
    var previewAnim by remember { mutableStateOf(NovaAnimationState.IDLE) }

    val canvasColor = MaterialTheme.colorScheme.background
    val glowPrimary = MaterialTheme.colorScheme.primaryContainer
    val glowSecondary = MaterialTheme.colorScheme.secondaryContainer

    LaunchedEffect(keySavedHint) {
        if (keySavedHint) {
            delay(2000)
            keySavedHint = false
        }
    }
    LaunchedEffect(picoSavedHint) {
        if (picoSavedHint) {
            delay(2000)
            picoSavedHint = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(color = canvasColor)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowPrimary.copy(alpha = 0.65f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.08f),
                        radius = size.width * 0.78f,
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.08f),
                    radius = size.width * 0.78f,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowSecondary.copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.55f),
                        radius = size.width * 0.65f,
                    ),
                    center = Offset(size.width * 0.12f, size.height * 0.55f),
                    radius = size.width * 0.65f,
                )
            }
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Hero Companion Banner
            item {
                val activePreview = if (uiState.isOverlayRunning) uiState.animationState else previewAnim
                HeroCompanionCard(
                    uiState = uiState,
                    previewAnim = activePreview,
                    hasOverlayPermission = permissions.hasOverlay,
                    onTapPreview = {
                        val all = NovaAnimationState.entries
                        previewAnim = all[(all.indexOf(previewAnim) + 1) % all.size]
                    },
                    onToggleOverlay = onToggleOverlay,
                    onShowPrivacy = { showNoticeDialog = true },
                )
            }

            // Status / Feedback banner
            if (uiState.statusMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            Text(
                                text = uiState.statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = onDismissStatus) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Dismiss message",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // First-Run Safety Notice
            if (!uiState.settings.hasAcceptedNotice) {
                item { FirstRunNoticeCard(onAccept = onAcceptNotice) }
            }

            // Permissions Checklist
            item {
                SectionCard(
                    icon = Icons.Outlined.Layers,
                    title = "Permissions",
                    subtitle = "Grant only what you want Nova to use",
                ) {
                    PermissionRow(
                        icon = Icons.Outlined.Layers,
                        title = "Overlay",
                        caption = if (permissions.hasOverlay) "Can float over other apps" else "Lets Nova's character appear on screen",
                        granted = permissions.hasOverlay,
                        buttonLabel = "Grant",
                        testTag = "perm_overlay_button",
                        onClick = onRequestOverlay,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(
                        icon = Icons.Outlined.AccessibilityNew,
                        title = "Accessibility",
                        caption = if (permissions.hasAccessibility) "Enabled • banking & settings blocked" else "Lets Nova tap, swipe, and type after you confirm",
                        granted = permissions.hasAccessibility,
                        buttonLabel = "Enable",
                        testTag = "perm_accessibility_button",
                        onClick = onRequestAccessibility,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(
                        icon = Icons.Outlined.Mic,
                        title = "Microphone",
                        caption = if (permissions.hasMicrophone) "Ready for voice & wake word" else "Used when you talk or enable wake word",
                        granted = permissions.hasMicrophone,
                        buttonLabel = "Allow",
                        testTag = "perm_mic_button",
                        onClick = onRequestMicrophone,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(
                        icon = Icons.Outlined.Notifications,
                        title = "Notifications",
                        caption = if (permissions.hasNotifications) "Shows Stop control & reminders" else "Shows Nova's Stop action and reminders",
                        granted = permissions.hasNotifications,
                        buttonLabel = "Allow",
                        testTag = "perm_notifications_button",
                        onClick = onRequestNotifications,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(
                        icon = Icons.Outlined.ScreenshotMonitor,
                        title = "Screen capture",
                        caption = if (permissions.hasScreenCapture) "Ready for single-frame viewing" else "Asked when Nova first looks at the screen",
                        granted = permissions.hasScreenCapture,
                        buttonLabel = "Allow",
                        testTag = "perm_screen_button",
                        onClick = onRequestScreenCapture,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(
                        icon = Icons.Outlined.Alarm,
                        title = "Exact alarms",
                        caption = if (permissions.hasExactAlarms) "Reminders fire right on time" else "Optional for exact-minute reminders",
                        granted = permissions.hasExactAlarms,
                        buttonLabel = "Set",
                        testTag = "perm_alarm_button",
                        onClick = onRequestExactAlarms,
                    )
                }
            }

            // Gemini API Key & Model Choice
            item {
                SectionCard(
                    icon = Icons.Outlined.Key,
                    title = "Gemini & voice",
                    subtitle = "Keys stay encrypted in EncryptedSharedPreferences",
                ) {
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = {
                            apiKeyDraft = it
                            keySavedHint = false
                        },
                        label = { Text("Gemini API key") },
                        placeholder = { Text("Paste your key here") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(
                                onClick = { showApiKey = !showApiKey },
                                modifier = Modifier.testTag("toggle_api_key_visibility"),
                            ) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_key_visibility),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input"),
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Button(
                            onClick = {
                                onSaveApiKey(apiKeyDraft)
                                keySavedHint = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("save_api_key_button"),
                        ) {
                            Text(if (keySavedHint) "Saved!" else "Save key")
                        }
                        Text(
                            text = if (uiState.settings.apiKey.isNotBlank()) "Key saved locally" else "No key saved",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (uiState.settings.apiKey.isNotBlank()) NovaSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Model Dropdown
                    ExposedDropdownMenuBox(
                        expanded = modelMenuExpanded,
                        onExpandedChange = { modelMenuExpanded = it },
                    ) {
                        OutlinedTextField(
                            value = uiState.settings.chatModel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Gemini model") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelMenuExpanded) },
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .testTag("model_dropdown"),
                        )
                        ExposedDropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false },
                        ) {
                            CHAT_MODEL_OPTIONS.forEach { modelOption ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (modelOption == DEFAULT_CHAT_MODEL) {
                                                "$modelOption (default)"
                                            } else {
                                                modelOption
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    },
                                    onClick = {
                                        onSelectChatModel(modelOption)
                                        modelMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    ToggleRow(
                        title = "Live voice (optional)",
                        description = "Off by default. Uses Gemini Live ($DEFAULT_LIVE_MODEL, voice $NOVA_VOICE_NAME); may require billing. Default uses Android SpeechRecognizer + TTS.",
                        checked = uiState.settings.liveVoiceEnabled,
                        testTag = "live_voice_switch",
                        onCheckedChange = onToggleLiveVoice,
                    )
                }
            }

            // Wake Word (Picovoice Porcupine)
            item {
                SectionCard(
                    icon = Icons.Outlined.Hearing,
                    title = "Wake word \"Nova\"",
                    subtitle = "Picovoice Porcupine • runs only when key is added",
                ) {
                    OutlinedTextField(
                        value = picoKeyDraft,
                        onValueChange = {
                            picoKeyDraft = it
                            picoSavedHint = false
                        },
                        label = { Text("Picovoice access key") },
                        placeholder = { Text("Paste free Picovoice key") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                        visualTransformation = if (showPicoKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPicoKey = !showPicoKey }) {
                                Icon(
                                    imageVector = if (showPicoKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_key_visibility),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("picovoice_key_input"),
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                onSavePicovoiceKey(picoKeyDraft)
                                picoSavedHint = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("save_picovoice_key_button"),
                        ) {
                            Text(if (picoSavedHint) "Saved!" else "Save key")
                        }
                        Text(
                            text = "Place custom file at assets/${WakeWord.CUSTOM_KEYWORD_ASSET}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    ToggleRow(
                        title = "Listen for \"Nova\"",
                        description = "Without a Picovoice key, wake word stays off and tapping Nova works as usual.",
                        checked = uiState.settings.wakeWordEnabled,
                        testTag = "wake_word_switch",
                        onCheckedChange = onToggleWakeWord,
                    )
                }
            }

            // Behavior Toggles
            item {
                SectionCard(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Behavior",
                    subtitle = "How Nova hangs out with you",
                ) {
                    ToggleRow(
                        title = "Companion mode",
                        description = "Off by default. When quiet for 60–150 seconds, Nova may say one short natural thing.",
                        checked = uiState.settings.companionModeEnabled,
                        testTag = "companion_mode_switch",
                        onCheckedChange = onToggleCompanionMode,
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    ToggleRow(
                        title = "Slow wandering",
                        description = "Nova gently drifts around the screen while idle or sleeping.",
                        checked = uiState.settings.wanderingEnabled,
                        testTag = "wandering_switch",
                        onCheckedChange = onToggleWandering,
                    )
                }
            }

            // Memory Card
            item {
                SectionCard(
                    icon = Icons.Outlined.Psychology,
                    title = "Memory",
                    subtitle = "Up to 50 safe facts • never passwords or IDs",
                    badgeText = "${uiState.memories.size} / ${MemoryStore.MAX_MEMORIES}",
                ) {
                    if (uiState.memories.isEmpty()) {
                        EmptyHintRow(
                            icon = Icons.Outlined.Psychology,
                            text = "Nothing saved yet. Tell Nova something safe, or say \"forget …\" anytime.",
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            uiState.memories.forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    ) {
                                        Text(
                                            text = item.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = { onDeleteMemory(item.id) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.cd_delete_memory),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { showClearMemoryDialog = true },
                        enabled = uiState.memories.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(
                            1.dp,
                            if (uiState.memories.isNotEmpty()) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("clear_memory_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear memory")
                    }
                }
            }

            // Reminders Card
            item {
                SectionCard(
                    icon = Icons.Outlined.Schedule,
                    title = "Reminders",
                    subtitle = "Saved across restarts • spoken aloud if voice is on",
                    badgeText = if (uiState.reminders.isEmpty()) null else "${uiState.reminders.size}",
                ) {
                    if (uiState.reminders.isEmpty()) {
                        EmptyHintRow(
                            icon = Icons.Outlined.Schedule,
                            text = "Say or type \"Remind me in 10 minutes to stretch\".",
                        )
                    } else {
                        val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            uiState.reminders.forEach { reminder ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = NovaSkyContainer.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = reminder.message,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = "Scheduled for ${timeFmt.format(Date(reminder.triggerAtMillis))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = { onCancelReminder(reminder.id) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.cd_delete_reminder),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    if (showNoticeDialog) {
        AlertDialog(
            onDismissRequest = { showNoticeDialog = false },
            title = { Text(stringResource(R.string.notice_title)) },
            text = { Text(stringResource(R.string.notice_body)) },
            confirmButton = {
                Button(onClick = { showNoticeDialog = false }) { Text("Got it") }
            },
        )
    }

    if (showClearMemoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearMemoryDialog = false },
            title = { Text("Clear Nova's memory?") },
            text = { Text("This removes all ${uiState.memories.size} saved facts from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearMemories()
                        showClearMemoryDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Clear all") }
            },
            dismissButton = {
                TextButton(onClick = { showClearMemoryDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun HeroCompanionCard(
    uiState: NovaUiState,
    previewAnim: NovaAnimationState,
    hasOverlayPermission: Boolean,
    onTapPreview: () -> Unit,
    onToggleOverlay: () -> Unit,
    onShowPrivacy: () -> Unit,
) {
    val statusLabel = when {
        uiState.isControllingScreen -> "Controlling screen"
        uiState.isVoiceConnecting -> "Connecting…"
        uiState.isVoiceActive -> "Listening"
        uiState.isWakeWordListening -> "Wake word ready"
        uiState.isOverlayRunning -> "Floating (tap to chat)"
        else -> "Ready to summon"
    }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            NovaVioletContainer.copy(alpha = 0.52f),
                            NovaRoseContainer.copy(alpha = 0.32f),
                            MaterialTheme.colorScheme.surface,
                        ),
                    ),
                )
                .padding(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Nova",
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Your personal AI phone buddy",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(
                                label = statusLabel,
                                containerColor = if (uiState.isOverlayRunning) NovaSuccessContainer else NovaVioletContainer,
                                contentColor = if (uiState.isOverlayRunning) NovaSuccess else NovaVioletPrimary,
                            )
                            StatusPill(
                                label = uiState.mood.label,
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(112.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onTapPreview)
                            .testTag("hero_nova_preview"),
                        contentAlignment = Alignment.Center,
                    ) {
                        CharacterView(
                            animationState = previewAnim,
                            mood = uiState.mood,
                            modifier = Modifier.size(108.dp),
                            contentDescriptionText = "Nova preview. Tap to cycle animation poses.",
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onToggleOverlay,
                        shape = RoundedCornerShape(16.dp),
                        colors = if (uiState.isOverlayRunning) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("summon_nova_button"),
                    ) {
                        Text(
                            text = when {
                                uiState.isOverlayRunning -> "Stop & hide Nova"
                                !hasOverlayPermission -> "Enable overlay & summon"
                                else -> "Summon Nova"
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    if (uiState.settings.hasAcceptedNotice) {
                        IconButton(onClick = onShowPrivacy) {
                            Icon(
                                imageVector = Icons.Outlined.PrivacyTip,
                                contentDescription = "View safety notice",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstRunNoticeCard(onAccept: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = NovaRoseContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.PrivacyTip,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.notice_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.notice_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(
                onClick = onAccept,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("accept_notice_button"),
            ) {
                Text(stringResource(R.string.notice_accept))
            }
        }
    }
}

@Composable
private fun SectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (badgeText != null) {
                    StatusPill(
                        label = badgeText,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    caption: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) NovaSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted) {
            StatusPill(
                label = "Granted",
                containerColor = NovaSuccessContainer,
                contentColor = NovaSuccess,
            )
        } else {
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag(testTag),
            ) {
                Text(buttonLabel)
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun EmptyHintRow(icon: ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusPill(label: String, containerColor: Color, contentColor: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
        )
    }
}
