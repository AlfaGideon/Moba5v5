package com.moba5v5.coach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.moba5v5.coach.data.Hero
import com.moba5v5.coach.data.Item
import com.moba5v5.coach.ui.ImageLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Распознавание героев/предметов по иконкам: перцептивный хэш (aHash + dHash).
// Шаблоны строятся из иконок API (герои head, предметы icon), кэшируются на диске.
// Совпадение = минимальное расстояние Хэмминга ниже порога. Лёгкий, без OpenCV/ML-моделей.
class IconMatcher(private val ctx: Context) {
    data class Template(val id: String, val kind: String, val a: Long, val d: Long)
    data class Match(val id: String, val kind: String, val distance: Int)

    private val templates = ArrayList<Template>()
    private val cacheFile = File(ctx.cacheDir, "icon_hashes.json")
    @Volatile var ready = false; private set

    // Порог расстояния (из 64 бит): меньше = строже. Иконки MLBB контрастные, 14 — рабочий компромисс.
    private val threshold = 14

    fun loadCached(): Boolean {
        return try {
            if (!cacheFile.exists()) return false
            val arr = JSONArray(cacheFile.readText())
            templates.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                templates.add(Template(o.getString("id"), o.getString("kind"), o.getLong("a"), o.getLong("d")))
            }
            ready = templates.isNotEmpty()
            ready
        } catch (_: Exception) { false }
    }

    // Построение шаблонов (фон): скачать иконки, захэшировать, сохранить.
    fun build(heroes: List<Hero>, items: Collection<Item>, loader: ImageLoader) {
        val fresh = ArrayList<Template>()
        for (h in heroes) {
            if (h.head.isEmpty()) continue
            val bmp = loader.getBitmap(h.head) ?: continue
            fresh.add(Template(h.id, "hero", aHash(bmp), dHash(bmp)))
        }
        for (it in items) {
            if (it.icon.isEmpty()) continue
            val bmp = loader.getBitmap(it.icon) ?: continue
            fresh.add(Template(it.id, "item", aHash(bmp), dHash(bmp)))
        }
        if (fresh.isEmpty()) return
        templates.clear(); templates.addAll(fresh)
        try {
            val arr = JSONArray()
            for (t in templates) arr.put(JSONObject().put("id", t.id).put("kind", t.kind).put("a", t.a).put("d", t.d))
            cacheFile.writeText(arr.toString())
        } catch (_: Exception) {}
        ready = true
    }

    fun match(crop: Bitmap, kind: String): Match? {
        if (!ready || crop.width < 4 || crop.height < 4) return null
        val a = aHash(crop); val d = dHash(crop)
        var best: Template? = null; var bestDist = Int.MAX_VALUE
        for (t in templates) {
            if (t.kind != kind) continue
            val dist = (java.lang.Long.bitCount(a xor t.a) + java.lang.Long.bitCount(d xor t.d)) / 2
            if (dist < bestDist) { bestDist = dist; best = t }
        }
        return if (best != null && bestDist <= threshold) Match(best.id, kind, bestDist) else null
    }

    fun matchRegion(src: Bitmap, rx: Int, ry: Int, rw: Int, rh: Int, kind: String): Match? {
        val x = rx.coerceIn(0, src.width - 1); val y = ry.coerceIn(0, src.height - 1)
        val w = rw.coerceAtMost(src.width - x); val h = rh.coerceAtMost(src.height - y)
        if (w < 4 || h < 4) return null
        return try { match(Bitmap.createBitmap(src, x, y, w, h), kind) } catch (_: Exception) { null }
    }

    companion object {
        private fun gray(bmp: Bitmap, w: Int, h: Int): IntArray {
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            val out = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val p = scaled.getPixel(x, y)
                out[y * w + x] = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
            }
            if (scaled != bmp) scaled.recycle()
            return out
        }
        // aHash 8x8: бит = яркость > средней.
        fun aHash(bmp: Bitmap): Long {
            val g = gray(bmp, 8, 8)
            val mean = g.average()
            var h = 0L
            for (i in 0 until 64) if (g[i] > mean) h = h or (1L shl i)
            return h
        }
        // dHash 9x8: бит = левый ярче правого (градиент).
        fun dHash(bmp: Bitmap): Long {
            val g = gray(bmp, 9, 8)
            var h = 0L; var bit = 0
            for (y in 0 until 8) for (x in 0 until 8) {
                if (g[y * 9 + x] > g[y * 9 + x + 1]) h = h or (1L shl bit)
                bit++
            }
            return h
        }
    }
}
