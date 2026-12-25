package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Single-frame MediaProjection capturer.
 * Requests permission on demand (never at launch), creates one compliant VirtualDisplay
 * per consent token (Android 14+ safe), grabs one frame downscaled to ~1080 px wide as JPEG,
 * and immediately discards raw bitmaps. Does not record video or store screenshots.
 */
object ScreenCapture {
    private const val TAG = "NovaScreenCapture"
    private const val TARGET_MAX_WIDTH = 1080
    private const val JPEG_QUALITY = 80

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    @Volatile
    private var pendingResultCode: Int = Activity.RESULT_CANCELED

    @Volatile
    private var pendingResultData: Intent? = null

    private var displayWidth = 1080
    private var displayHeight = 1920
    private var displayDensity = 420

    fun hasConsent(): Boolean =
        mediaProjection != null || (pendingResultCode == Activity.RESULT_OK && pendingResultData != null)

    fun storeConsent(resultCode: Int, data: Intent?) {
        if (resultCode == Activity.RESULT_OK && data != null) {
            pendingResultCode = resultCode
            pendingResultData = data
            NovaState.setScreenCaptureReady(true)
        }
    }

    /**
     * Must be called AFTER OverlayService promotes itself with FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION.
     */
    fun ensureProjectionStarted(context: Context): Boolean {
        if (mediaProjection != null && virtualDisplay != null && imageReader != null) {
            return true
        }
        val data = pendingResultData ?: return false
        if (pendingResultCode != Activity.RESULT_OK) return false

        val pm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            pm.getMediaProjection(pendingResultCode, data)
        } catch (e: Exception) {
            Log.e(TAG, "getMediaProjection failed", e)
            clearConsent()
            return false
        } ?: return false

        // Token is consumed once getMediaProjection succeeds on Android 14+
        pendingResultCode = Activity.RESULT_CANCELED
        pendingResultData = null

        val dm = context.resources.displayMetrics
        displayWidth = dm.widthPixels.coerceAtLeast(360)
        displayHeight = dm.heightPixels.coerceAtLeast(640)
        displayDensity = dm.densityDpi.coerceAtLeast(160)

        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    release()
                }
            },
            Handler(Looper.getMainLooper()),
        )

        val reader = ImageReader.newInstance(displayWidth, displayHeight, PixelFormat.RGBA_8888, 2)
        val display = try {
            projection.createVirtualDisplay(
                "NovaSingleFrame",
                displayWidth,
                displayHeight,
                displayDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                null,
            )
        } catch (e: Exception) {
            Log.e(TAG, "createVirtualDisplay failed", e)
            reader.close()
            projection.stop()
            clearConsent()
            return false
        }

        mediaProjection = projection
        imageReader = reader
        virtualDisplay = display
        NovaState.setScreenCaptureReady(true)
        return true
    }

    suspend fun captureSingleFrameJpegBase64(context: Context): String? = withContext(Dispatchers.IO) {
        if (!ensureProjectionStarted(context)) return@withContext null
        val reader = imageReader ?: return@withContext null

        // Retry briefly for a fresh frame after VirtualDisplay initialization
        var image = reader.acquireLatestImage()
        var attempts = 0
        while (image == null && attempts < 10) {
            delay(80)
            image = reader.acquireLatestImage()
            attempts++
        }
        if (image == null) return@withContext null

        var fullBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width

            fullBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888,
            )
            fullBitmap.copyPixelsFromBuffer(buffer)

            val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, image.width, image.height)
            if (cropped !== fullBitmap) {
                fullBitmap.recycle()
                fullBitmap = cropped
            }

            scaledBitmap = if (fullBitmap.width > TARGET_MAX_WIDTH) {
                val scale = TARGET_MAX_WIDTH.toFloat() / fullBitmap.width.toFloat()
                val newH = (fullBitmap.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(fullBitmap, TARGET_MAX_WIDTH, newH, true)
            } else {
                fullBitmap
            }

            val out = ByteArrayOutputStream()
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "Frame capture failed", e)
            null
        } finally {
            image.close()
            if (scaledBitmap != null && scaledBitmap !== fullBitmap) {
                runCatching { scaledBitmap.recycle() }
            }
            runCatching { fullBitmap?.recycle() }
        }
    }

    fun release() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        clearConsent()
    }

    private fun clearConsent() {
        pendingResultCode = Activity.RESULT_CANCELED
        pendingResultData = null
        NovaState.setScreenCaptureReady(false)
    }
}
