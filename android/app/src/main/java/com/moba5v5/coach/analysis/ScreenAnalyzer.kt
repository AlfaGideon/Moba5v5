package com.moba5v5.coach.analysis

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

// Анализ экрана v2: on-device OCR (ML Kit) + распознавание иконок (IconMatcher).
// Определяет: какой экран игры открыт (драфт/подготовка/матч/магазин), какого героя
// выбрал игрок, какие предметы уже куплены, минуту и фазу. Обновление ~1 раз/сек.
//
// ВАЖНО про точность: классификация экрана по OCR надёжна; распознавание героя/предметов
// по перцептивному хэшу работает лучше всего на крупных иконках (экран подготовки, драфт),
// в матче иконки мелкие — порог строгий, чтобы не давать ложных срабатываний. Регионы
// подобраны под ландшафтный MLBB и масштабируются под разрешение кадра.
class ScreenAnalyzer(private val matcher: IconMatcher? = null) {
    data class ScreenState(
        val screen: String,          // draft | prep | ingame | shop | unknown
        val heroId: String?,         // распознанный выбранный герой
        val heroDistance: Int,       // расстояние Хэмминга (меньше = увереннее)
        val boughtItems: List<String>,
        val minute: Int,
        val phase: String,
        val raw: String,
    )

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun analyze(bitmap: Bitmap, onResult: (ScreenState) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { onResult(parse(bitmap, it.text)) }
            .addOnFailureListener { onResult(parse(bitmap, "")) }
    }

    private fun parse(bitmap: Bitmap, text: String): ScreenState {
        val lower = text.lowercase()
        val timer = Regex("(\\d{1,2}):(\\d{2})").find(text)
        val minute = timer?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val screen = when {
            lower.contains("emblem") || lower.contains("талант") || lower.contains("заклинание") ||
                lower.contains("подготов") || lower.contains("loadout") || lower.contains("battle spell") -> "prep"
            lower.contains("ban") || lower.contains("pick") || lower.contains("бан") ||
                lower.contains("выбор") || lower.contains("draft") -> "draft"
            lower.contains("shop") || lower.contains("магазин") || lower.contains("купить") ||
                lower.contains("purchase") || lower.contains("gold") && lower.contains("buy") -> "shop"
            timer != null -> "ingame"
            else -> "unknown"
        }
        val phase = when { minute <= 0 -> "unknown"; minute < 5 -> "early"; minute < 12 -> "mid"; else -> "late" }

        // Распознавание героя по иконкам в характерных регионах экрана.
        var heroId: String? = null; var heroDist = Int.MAX_VALUE
        val m = matcher
        if (m != null && m.ready) {
            for (r in heroRegions(screen, bitmap.width, bitmap.height)) {
                val hit = m.matchRegion(bitmap, r[0], r[1], r[2], r[3], "hero")
                if (hit != null && hit.distance < heroDist) { heroDist = hit.distance; heroId = hit.id }
            }
        }
        // Купленные предметы: иконки в панели предметов (матч/магазин).
        val bought = ArrayList<String>()
        if (m != null && m.ready && (screen == "ingame" || screen == "shop")) {
            for (r in itemRegions(bitmap.width, bitmap.height)) {
                val hit = m.matchRegion(bitmap, r[0], r[1], r[2], r[3], "item")
                if (hit != null && !bought.contains(hit.id)) bought.add(hit.id)
            }
        }
        return ScreenState(screen, heroId, if (heroDist == Int.MAX_VALUE) 99 else heroDist, bought, minute, phase, text.take(400))
    }

    private fun heroRegions(screen: String, w: Int, h: Int): List<IntArray> {
        fun r(fx: Double, fy: Double, fw: Double, fh: Double) =
            intArrayOf((w * fx).toInt(), (h * fy).toInt(), (w * fw).toInt(), (h * fh).toInt())
        return when (screen) {
            // Экран подготовки: крупный портрет героя слева.
            "prep" -> listOf(r(0.02, 0.22, 0.20, 0.50), r(0.03, 0.30, 0.16, 0.40))
            // Драфт: портреты по краям (союзники слева, враги справа) + баны сверху.
            "draft" -> listOf(
                r(0.01, 0.20, 0.08, 0.16), r(0.01, 0.40, 0.08, 0.16), r(0.01, 0.60, 0.08, 0.16),
                r(0.91, 0.20, 0.08, 0.16), r(0.91, 0.40, 0.08, 0.16), r(0.91, 0.60, 0.08, 0.16),
            )
            else -> emptyList()
        }
    }

    private fun itemRegions(w: Int, h: Int): List<IntArray> {
        // Панель предметов в матче: нижний правый угол, 6 ячеек.
        val out = ArrayList<IntArray>()
        val y = (h * 0.80).toInt(); val cellH = (h * 0.13).toInt()
        val startX = (w * 0.60).toInt(); val cellW = (w * 0.062).toInt()
        for (i in 0 until 6) out.add(intArrayOf(startX + i * cellW, y, cellW, cellH))
        return out
    }
}
