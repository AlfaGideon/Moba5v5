package com.moba5v5.coach.update

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.moba5v5.coach.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// OTA-обновление: проверяет последний GitHub Release, сравнивает версию, скачивает APK и
// запускает установку. Все APK подписаны одним фиксированным ключом (секреты CI) — поэтому
// обновление встаёт поверх прежней версии с сохранением данных. Android требует подтверждения
// установки пользователем (тихая установка без системных прав невозможна).
class Updater(private val activity: Activity) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val repo = "AlfaGideon/Moba5v5"

    private fun currentVersion(): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    // manual=true — кнопка (показывает статусы); false — тихая проверка при запуске.
    fun check(manual: Boolean) {
        if (manual) toast(activity.getString(R.string.update_checking))
        scope.launch {
            val rel = withContext(Dispatchers.IO) { latestRelease() }
            if (rel == null) { if (manual) toast(activity.getString(R.string.update_fail)); return@launch }
            val tag = rel.optString("tag_name").removePrefix("v")
            val apk = findApkUrl(rel)
            if (apk == null || tag.isEmpty()) {
                if (manual) toast(activity.getString(R.string.update_none, currentVersion()))
                return@launch
            }
            if (isNewer(tag, currentVersion())) promptUpdate(tag, apk)
            else if (manual) toast(activity.getString(R.string.update_none, currentVersion()))
        }
    }

    private fun promptUpdate(tag: String, url: String) {
        AlertDialog.Builder(activity)
            .setTitle("COACH $tag")
            .setMessage(activity.getString(R.string.update_available, tag))
            .setPositiveButton("Скачать и установить") { _, _ -> download(url) }
            .setNegativeButton("Позже", null)
            .show()
    }

    private fun download(url: String) {
        val dialog = AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.update_downloading))
            .setCancelable(false)
            .show()
        scope.launch {
            val file = withContext(Dispatchers.IO) { fetchApk(url) }
            dialog.dismiss()
            if (file == null) { toast(activity.getString(R.string.update_fail)); return@launch }
            install(file)
        }
    }

    private fun install(file: File) {
        // Android 8+: нужно разрешение «установка из неизвестных источников» для этого приложения.
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            toast(activity.getString(R.string.update_install_perm))
            try {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            } catch (_: Exception) {}
            return
        }
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (e: Exception) {
            toast("Не удалось запустить установку: ${e.message}")
        }
    }

    // ---- Сеть (на IO-потоке) ----
    private fun latestRelease(): JSONObject? = try {
        val body = httpGet("https://api.github.com/repos/$repo/releases/latest")
        if (body.isNotEmpty()) JSONObject(body) else null
    } catch (e: Exception) { null }

    private fun findApkUrl(rel: JSONObject): String? {
        val assets = rel.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val name = a.optString("name")
            if (name.endsWith(".apk")) return a.optString("browser_download_url").ifEmpty { null }
        }
        return null
    }

    private fun fetchApk(url: String): File? = try {
        val dir = File(activity.cacheDir, "updates"); dir.mkdirs()
        val out = File(dir, "coach-update.apk")
        val conn = openFollowingRedirects(url)
        try {
            conn.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
        } finally { conn.disconnect() }
        if (out.length() > 0) out else null
    } catch (e: Exception) { null }

    private fun httpGet(url: String): String {
        val conn = openFollowingRedirects(url)
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }

    // HttpURLConnection не следует редиректам между протоколами/хостами автоматически —
    // GitHub отдаёт APK через редирект на подписанный URL, следуем вручную (до 5 переходов).
    private fun openFollowingRedirects(url: String): HttpURLConnection {
        var current = url
        for (hop in 0 until 5) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.setRequestProperty("User-Agent", "COACH-Android-Updater")
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrEmpty()) throw Exception("redirect without Location")
                current = loc
                continue
            }
            if (code !in 200..299) { conn.disconnect(); throw Exception("HTTP $code") }
            return conn
        }
        throw Exception("too many redirects")
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.trim().toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.trim().toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()

    fun close() { scope.cancel() }
}
