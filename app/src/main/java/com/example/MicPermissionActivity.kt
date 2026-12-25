package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Transparent trampoline Activity used strictly on demand to request:
 * - RECORD_AUDIO when voice/wake-word starts
 * - MediaProjection consent when see_screen() is first requested
 */
class MicPermissionActivity : ComponentActivity() {

    companion object {
        const val EXTRA_REQUEST_TYPE = "extra_request_type"
        const val TYPE_MIC = "mic"
        const val TYPE_SCREEN_CAPTURE = "screen_capture"
        const val EXTRA_START_VOICE_AFTER = "extra_start_voice_after"
    }

    private var startVoiceAfter = true

    private val requestMicLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (startVoiceAfter) {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, OverlayService::class.java).apply {
                        action = OverlayService.ACTION_START_VOICE
                    },
                )
            }
        } else {
            NovaState.setStatusMessage("Microphone permission is needed for voice and wake word.")
        }
        closeQuietly()
    }

    private val requestProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            ScreenCapture.storeConsent(result.resultCode, result.data)
            NovaState.setStatusMessage("Screen capture enabled for single-frame viewing.")
            if (NovaState.uiState.value.isOverlayRunning) {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, OverlayService::class.java).apply {
                        action = OverlayService.ACTION_SCREEN_CONSENT_READY
                    },
                )
            }
        } else {
            NovaState.setStatusMessage("Screen capture permission wasn't granted.")
        }
        closeQuietly()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val type = intent.getStringExtra(EXTRA_REQUEST_TYPE) ?: TYPE_MIC
        startVoiceAfter = intent.getBooleanExtra(EXTRA_START_VOICE_AFTER, true)

        when (type) {
            TYPE_SCREEN_CAPTURE -> {
                val pm = getSystemService(MediaProjectionManager::class.java)
                requestProjectionLauncher.launch(pm.createScreenCaptureIntent())
            }
            else -> {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    if (startVoiceAfter) {
                        ContextCompat.startForegroundService(
                            this,
                            Intent(this, OverlayService::class.java).apply {
                                action = OverlayService.ACTION_START_VOICE
                            },
                        )
                    }
                    closeQuietly()
                } else {
                    requestMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    private fun closeQuietly() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
