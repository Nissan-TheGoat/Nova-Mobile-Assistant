package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Invisible trampoline Activity used strictly when the user taps the floating Nova character
 * to start voice and RECORD_AUDIO hasn't been granted yet.
 */
class MicPermissionActivity : ComponentActivity() {

    private val requestMicLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            val intent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_START_VOICE
            }
            ContextCompat.startForegroundService(this, intent)
        } else {
            NovaState.setStatusMessage("Microphone permission is needed to talk to Nova.")
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            val intent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_START_VOICE
            }
            ContextCompat.startForegroundService(this, intent)
            finish()
        } else {
            requestMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
