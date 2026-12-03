package com.moba5v5.coach.analysis

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

// Анализ экрана: on-device OCR (ML Kit, офлайн). v1 — фаза + таймер.
// Распознавание героев по иконкам (шаблоны/perceptual hash) — следующий этап.
class ScreenAnalyzer {
    data class Analysis(val phase: String, val minute: Int, val raw: String)

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun analyze(bitmap: Bitmap, onResult: (Analysis) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { onResult(parse(it.text)) }
            .addOnFailureListener { onResult(Analysis("unknown", 0, "")) }
    }

    private fun parse(text: String): Analysis {
        val lower = text.lowercase()
        val timer = Regex("(\\d{1,2}):(\\d{2})").find(text)
        val minute = timer?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val phase = when {
            lower.contains("ban") || lower.contains("pick") || lower.contains("бан") || lower.contains("выбор") -> "draft"
            timer != null -> "ingame"
            else -> "unknown"
        }
        return Analysis(phase, minute, text.take(400))
    }
}
