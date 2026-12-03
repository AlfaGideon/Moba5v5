package com.moba5v5.coach.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

// Лёгкий загрузчик иконок героев/предметов (API отдаёт URL картинок).
// Без сторонних библиотек: LRU в памяти + кэш на диске, поток на пул.
// Игроки узнают предметы визуально, поэтому иконки обязательны в виджете.
class ImageLoader(private val ctx: Context) {
    private val mem = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val dir = File(ctx.cacheDir, "icons").apply { mkdirs() }

    fun load(url: String?, into: ImageView, placeholder: Int = android.R.drawable.ic_menu_gallery) {
        if (url.isNullOrEmpty()) { into.setImageResource(placeholder); return }
        mem.get(url)?.let { into.setImageBitmap(it); return }
        into.setImageResource(placeholder)
        into.tag = url
        pool.execute {
            val bmp = disk(url) ?: fetch(url)
            if (bmp != null) {
                mem.put(url, bmp)
                main.post { if (into.tag == url) into.setImageBitmap(bmp) }
            }
        }
    }

    // Синхронно (вызывать в фоне): битмап из памяти/диска/сети — для IconMatcher.
    fun getBitmap(url: String): Bitmap? {
        mem.get(url)?.let { return it }
        val bmp = disk(url) ?: fetch(url)
        if (bmp != null) mem.put(url, bmp)
        return bmp
    }

    private fun key(url: String): String =
        MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun disk(url: String): Bitmap? = try {
        val f = File(dir, key(url))
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    } catch (_: Exception) { null }

    private fun fetch(url: String): Bitmap? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "COACH")
        val bmp = if (c.responseCode == 200) BitmapFactory.decodeStream(c.inputStream) else null
        c.disconnect()
        if (bmp != null) {
            try { File(dir, key(url)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } } catch (_: Exception) {}
        }
        bmp
    } catch (_: Exception) { null }

    companion object {
        @Volatile private var instance: ImageLoader? = null
        fun get(ctx: Context): ImageLoader = instance ?: synchronized(this) {
            instance ?: ImageLoader(ctx.applicationContext).also { instance = it }
        }
    }
}
