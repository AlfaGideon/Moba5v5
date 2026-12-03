package com.moba5v5.coach.analysis

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

// Анализ экрана v3. Классификация экрана — по ИКОНКАМ (языконезависимо, работает и на
// русском UI MLBB) + таймеру (латинские цифры). ML Kit OCR (латиница) даёт таймер и англ.
// ключевые слова как дополнительный сигнал. IconMatcher узнаёт героя и купленные предметы.
//
// Почему не текст: ML Kit не распознаёт кириллицу, а русский UI MLBB — кириллица. Поэтому
// опираемся на визуальные иконки героев/предметов (они одинаковы на любом языке) + таймер.
// Надёжнее всего на крупных портретах (подготовка/драфт); в матче иконки мелкие — порог строгий.
class ScreenAnalyzer(private val matcher: IconMatcher? = null) {
    data class ScreenState(
        val screen: String,          // draft | prep | ingame | shop | unknown
        val heroId: String?,
        val heroDistance: Int,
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
        val w = bitmap.width; val h = bitmap.height
        val m = matcher

        // Сбор визуальных свидетельств по иконкам.
        var prepHero: IconMatcher.Match? = null
        var draftLeft = 0; var draftRight = 0
        var bestHero: IconMatcher.Match? = null
        val barItems = ArrayList<String>()
        var shopItems = 0
        if (m != null && m.ready) {
            prepHero = m.matchRegion(bitmap, (w * 0.02).toInt(), (h * 0.22).toInt(), (w * 0.20).toInt(), (h * 0.50).toInt(), "hero")
            for (fy in listOf(0.20, 0.40, 0.60)) {
                val l = m.matchRegion(bitmap, (w * 0.01).toInt(), (h * fy).toInt(), (w * 0.08).toInt(), (h * 0.16).toInt(), "hero")
                val r = m.matchRegion(bitmap, (w * 0.91).toInt(), (h * fy).toInt(), (w * 0.08).toInt(), (h * 0.16).toInt(), "hero")
                if (l != null) { draftLeft++; if (bestHero == null || l.distance < bestHero!!.distance) bestHero = l }
                if (r != null) draftRight++
            }
            for (r in itemBarRegions(w, h)) {
                val hit = m.matchRegion(bitmap, r[0], r[1], r[2], r[3], "item")
                if (hit != null && !barItems.contains(hit.id)) barItems.add(hit.id)
            }
            for (r in shopGridRegions(w, h)) {
                val hit = m.matchRegion(bitmap, r[0], r[1], r[2], r[3], "item")
                if (hit != null) shopItems++
            }
        }

        // Классификация: таймер и иконки — основные сигналы; англ. слова — запасные.
        val screen = when {
            timer != null -> "ingame"
            draftLeft > 0 && draftRight > 0 -> "draft"
            prepHero != null -> "prep"
            shopItems >= 4 -> "shop"
            lower.contains("emblem") || lower.contains("talent") || lower.contains("loadout") -> "prep"
            lower.contains("ban") || lower.contains("pick") || lower.contains("draft") -> "draft"
            lower.contains("shop") || lower.contains("purchase") -> "shop"
            lower.contains("убийств") || lower.contains("смерт") -> "ingame"
            else -> "unknown"
        }
        val phase = when { minute <= 0 -> "unknown"; minute < 5 -> "early"; minute < 12 -> "mid"; else -> "late" }

        // Выбранный герой: на подготовке — крупный портрет; в драфте — лучший слева.
        val hero = if (screen == "prep") prepHero else bestHero
        val bought = when (screen) {
            "ingame" -> barItems
            "shop" -> barItems
            else -> emptyList()
        }
        val dbg = "иконки: prep=${prepHero != null} draftL=$draftLeft draftR=$draftRight shop=$shopItems bar=${barItems.size}" + (if (text.isNotEmpty()) " · OCR: ${text.take(60)}" else "")
        return ScreenState(screen, hero?.id, hero?.distance ?: 99, bought, minute, phase, dbg)
    }

    private fun itemBarRegions(w: Int, h: Int): List<IntArray> {
        val out = ArrayList<IntArray>()
        val y = (h * 0.80).toInt(); val cellH = (h * 0.13).toInt()
        val startX = (w * 0.60).toInt(); val cellW = (w * 0.062).toInt()
        for (i in 0 until 6) out.add(intArrayOf(startX + i * cellW, y, cellW, cellH))
        return out
    }

    private fun shopGridRegions(w: Int, h: Int): List<IntArray> {
        val out = ArrayList<IntArray>()
        val cw = (w * 0.10).toInt(); val ch = (h * 0.16).toInt()
        for (row in 0 until 3) for (col in 0 until 4) {
            out.add(intArrayOf((w * 0.30).toInt() + col * cw, (h * 0.25).toInt() + row * ch, cw, ch))
        }
        return out
    }
}
