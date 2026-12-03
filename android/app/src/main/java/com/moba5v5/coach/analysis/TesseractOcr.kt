package com.moba5v5.coach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

// Русский/кириллический OCR через Tesseract (tessdata rus+eng лежит в assets/tessdata).
// ML Kit on-device не распознаёт кириллицу — Tesseract закрывает русский UI MLBB.
// traineddata копируется из assets в приватный каталог (Tesseract требует файловый путь),
// инициализация тяжёлая (~8 МБ, ~1 c) — вызывать на фоновом потоке.
class TesseractOcr(context: Context) {
    private var api: TessBaseAPI? = null
    @Volatile var ready = false; private set

    init {
        try {
            val root = File(context.filesDir, "tesseract")
            val tessDir = File(root, "tessdata")
            tessDir.mkdirs()
            for (lang in listOf("rus", "eng")) {
                val out = File(tessDir, "$lang.traineddata")
                if (!out.exists() || out.length() == 0L) {
                    context.assets.open("tessdata/$lang.traineddata").use { input ->
                        out.outputStream().use { input.copyTo(it) }
                    }
                }
            }
            val a = TessBaseAPI()
            if (a.init(root.absolutePath, "rus+eng")) {
                // Разреженный текст — на скриншоте надписи разбросаны по экрану.
                a.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                api = a
                ready = true
            } else {
                a.recycle()
                Log.w("TesseractOcr", "init failed")
            }
        } catch (e: Throwable) {
            Log.w("TesseractOcr", "init error: ${e.message}")
        }
    }

    // Синхронно, дорого (~0.5–2 c на кадр) — только на фоновом потоке.
    @Synchronized
    fun recognize(bitmap: Bitmap): String {
        val a = api ?: return ""
        return try {
            a.setImage(bitmap)
            val t = a.getUTF8Text() ?: ""
            a.clear()
            t
        } catch (e: Throwable) {
            ""
        }
    }

    @Synchronized
    fun close() {
        try { api?.recycle() } catch (_: Throwable) {}
        api = null
        ready = false
    }
}
