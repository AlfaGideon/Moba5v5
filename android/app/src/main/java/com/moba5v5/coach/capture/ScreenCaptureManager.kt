package com.moba5v5.coach.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper

// Захват экрана через MediaProjection. Кадры ~1/сек, уменьшенные, для OCR.
class ScreenCaptureManager(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val onFrame: (Bitmap) -> Unit
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var last = 0L
    private val callback = object : MediaProjection.Callback() { override fun onStop() { stop() } }

    fun start() {
        val dm = ctx.resources.displayMetrics
        val cw = (dm.widthPixels / 2).coerceAtLeast(2)
        val ch = (dm.heightPixels / 2).coerceAtLeast(2)
        val reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        projection.registerCallback(callback, handler)
        virtualDisplay = projection.createVirtualDisplay(
            "coach", cw, ch, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler
        )
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            val now = System.currentTimeMillis()
            if (now - last < 1000) { image.close(); return@setOnImageAvailableListener }
            last = now
            try {
                val bmp = toBitmap(image, cw, ch)
                if (bmp != null) onFrame(bmp)
            } catch (_: Exception) {
            } finally { image.close() }
        }, handler)
    }

    private fun toBitmap(image: Image, w: Int, h: Int): Bitmap? {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * w
        val bmp = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(buffer)
        return if (rowPadding == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, w, h)
    }

    fun stop() {
        try { virtualDisplay?.release(); imageReader?.close(); projection.stop() } catch (_: Exception) {}
        virtualDisplay = null; imageReader = null
    }
}
