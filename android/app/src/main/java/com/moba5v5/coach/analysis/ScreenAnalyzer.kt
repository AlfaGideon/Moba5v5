package com.moba5v5.coach.analysis

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

// Анализ экрана v4. Классификация — по ИКОНКАМ (языконезависимо) + таймеру (латинские цифры).
// ML Kit OCR (латиница) даёт таймер и англ. ключевые слова. Tesseract (rus+eng) закрывает
// кириллицу: включается как fallback, когда иконки+латиница не определили экран (экономит время).
// IconMatcher узнаёт героя и купленные предметы по визуальным иконкам (одинаковы на любом языке).
//
// Весь OCR идёт на одном фоновом потоке; кадры, пришедшие пока идёт анализ, отбрасываются (busy),
// чтобы не копить очередь. Результат возвращается на main-поток (трогает View в оверлее).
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

    // Tesseract инициализируется в фоне и присваивается оверлеем, когда готов.
    @Volatile var tess: TesseractOcr? = null

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    private class Evidence(
        val prepHero: IconMatcher.Match?,
        val draftLeft: Int,
        val draftRight: Int,
        val bestHero: IconMatcher.Match?,
        val barItems: List<String>,
        val shopItems: Int,
    )

    // Занят ли анализатор текущим кадром (захват не копирует новый кадр в это время).
    fun isBusy(): Boolean = busy.get()

    fun analyze(bitmap: Bitmap, onResult: (ScreenState) -> Unit) {
        if (!busy.compareAndSet(false, true)) return  // предыдущий кадр ещё анализируется — пропускаем
        worker.execute {
            var state = ScreenState("unknown", null, 99, emptyList(), 0, "unknown", "")
            try {
                val latin = try {
                    Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 3, TimeUnit.SECONDS).text
                } catch (e: Exception) { "" }
                val ev = gather(bitmap)
                state = classify(ev, latin, false)
                val t = tess
                if (state.screen == "unknown" && t != null && t.ready) {
                    // Даунскейл для скорости Tesseract на полном скриншоте.
                    val small = if (bitmap.width > 720)
                        Bitmap.createScaledBitmap(bitmap, 720, (720f * bitmap.height / bitmap.width).toInt().coerceAtLeast(1), true)
                    else bitmap
                    val cyr = try { t.recognize(small) } catch (e: Exception) { "" }
                    if (small !== bitmap) small.recycle()
                    if (cyr.isNotBlank()) state = classify(ev, latin + "\n" + cyr, true)
                }
            } catch (e: Exception) {
                state = ScreenState("unknown", null, 99, emptyList(), 0, "unknown", "analyze error: ${e.message}")
            } finally {
                busy.set(false)
            }
            val out = state
            main.post { onResult(out) }
        }
    }

    // Сбор визуальных свидетельств по иконкам (без текста).
    private fun gather(bitmap: Bitmap): Evidence {
        val w = bitmap.width; val h = bitmap.height
        val m = matcher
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
        return Evidence(prepHero, draftLeft, draftRight, bestHero, barItems, shopItems)
    }

    // Классификация: таймер и иконки — основные сигналы; англ./рус. слова — запасные.
    private fun classify(ev: Evidence, text: String, usedTess: Boolean): ScreenState {
        val lower = text.lowercase()
        val timer = Regex("(\\d{1,2}):(\\d{2})").find(text)
        val minute = timer?.groupValues?.get(1)?.toIntOrNull() ?: 0

        val screen = when {
            timer != null -> "ingame"
            ev.draftLeft > 0 && ev.draftRight > 0 -> "draft"
            ev.prepHero != null -> "prep"
            ev.shopItems >= 4 -> "shop"
            lower.contains("emblem") || lower.contains("talent") || lower.contains("loadout") -> "prep"
            lower.contains("эмблем") || lower.contains("талант") || lower.contains("заклинани") || lower.contains("подготовк") -> "prep"
            lower.contains("ban") || lower.contains("pick") || lower.contains("draft") -> "draft"
            lower.contains("запрет") || lower.contains("выбор героя") -> "draft"
            lower.contains("shop") || lower.contains("purchase") -> "shop"
            lower.contains("магазин") || lower.contains("купить") || lower.contains("предмет") -> "shop"
            lower.contains("убийств") || lower.contains("смерт") || lower.contains("помощь") -> "ingame"
            else -> "unknown"
        }
        val phase = when { minute <= 0 -> "unknown"; minute < 5 -> "early"; minute < 12 -> "mid"; else -> "late" }

        val hero = if (screen == "prep") ev.prepHero else ev.bestHero
        val bought = when (screen) {
            "ingame" -> ev.barItems
            "shop" -> ev.barItems
            else -> emptyList()
        }
        val dbg = "иконки: prep=${ev.prepHero != null} draftL=${ev.draftLeft} draftR=${ev.draftRight} shop=${ev.shopItems} bar=${ev.barItems.size}" +
            (if (usedTess) " · Tesseract✓" else "") +
            (if (text.isNotEmpty()) " · OCR: ${text.take(60)}" else "")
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
