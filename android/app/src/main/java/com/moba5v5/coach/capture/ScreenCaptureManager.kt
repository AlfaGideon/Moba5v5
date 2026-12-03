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
import android.os.HandlerThread
import android.os.Looper

// Непрерывный захват экрана через MediaProjection (без ограничения 1 кадр/сек).
// Кадры приходят с частотой дисплея на фоновом потоке. Копируем кадр в буфер ТОЛЬКО когда
// анализатор свободен (isBusy == false): так мы не тратим время на кадры, которые всё равно
// пропустим, а задержка до результата равна времени одного анализа, а не интервалу опроса.
// Буфер переиспользуется — без новой аллокации Bitmap на каждый кадр.
class ScreenCaptureManager(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val isBusy: () -> Boolean,
    private val onFrame: (Bitmap) -> Unit
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var frameBmp: Bitmap? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val callback = object : MediaProjection.Callback() { override fun onStop() { stop() } }

    fun start() {
        val dm = ctx.resources.displayMetrics
        val cw = (dm.widthPixels / 2).coerceAtLeast(2)
        val ch = (dm.heightPixels / 2).coerceAtLeast(2)
        val bgThread = HandlerThread("coach-capture").also { it.start() }
        thread = bgThread
        val reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        frameBmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        projection.registerCallback(callback, mainHandler)
        virtualDisplay = projection.createVirtualDisplay(
            "coach", cw, ch, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, mainHandler
        )
        reader.setOnImageAvailableListener({ r ->
            // acquireLatestImage: берём самый свежий кадр, старые сбрасываем.
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (isBusy()) return@setOnImageAvailableListener  // анализатор занят — кадр не копируем
                val bmp = fill(image, cw, ch) ?: return@setOnImageAvailableListener
                onFrame(bmp)
            } catch (_: Exception) {
            } finally { image.close() }
        }, Handler(bgThread.looper))
    }

    // Быстрый путь: буфер подходит по строкам без паддинга — копируем в переиспользуемый Bitmap.
    private fun fill(image: Image, w: Int, h: Int): Bitmap? {
        val plane = image.planes[0]
        val rowPadding = plane.rowStride - plane.pixelStride * w
        if (rowPadding != 0) return toBitmapPadded(image, w, h)
        val dst = frameBmp ?: return null
        dst.copyPixelsFromBuffer(plane.buffer)
        return dst
    }

    // Медленный путь (есть паддинг строк): создаём Bitmap и обрезаем.
    private fun toBitmapPadded(image: Image, w: Int, h: Int): Bitmap? {
        val plane = image.planes[0]
        val rowPadding = plane.rowStride - plane.pixelStride * w
        val bmp = Bitmap.createBitmap(w + rowPadding / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(plane.buffer)
        return Bitmap.createBitmap(bmp, 0, 0, w, h)
    }

    fun stop() {
        try { virtualDisplay?.release(); imageReader?.close(); projection.stop() } catch (_: Exception) {}
        try { thread?.quitSafely() } catch (_: Exception) {}
        virtualDisplay = null; imageReader = null; thread = null
        frameBmp?.recycle(); frameBmp = null
    }
}
