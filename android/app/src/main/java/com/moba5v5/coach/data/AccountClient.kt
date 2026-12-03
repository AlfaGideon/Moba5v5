package com.moba5v5.coach.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Аккаунт Moonton: вход по внутриигровому коду → JWT → профиль/пул/винрейт.
class AccountClient(private val ctx: Context) {
    private val base = "https://arena.rone.dev/api"
    private val prefs = ctx.getSharedPreferences("coach_account", Context.MODE_PRIVATE)
    var jwt: String? = prefs.getString("jwt", null)
    val connected: Boolean get() = !jwt.isNullOrEmpty()

    private suspend fun req(method: String, path: String, body: JSONObject? = null, auth: Boolean = false): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val c = URL("$base$path").openConnection() as HttpURLConnection
            c.connectTimeout = 12000; c.readTimeout = 12000; c.requestMethod = method
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            if (auth && jwt != null) c.setRequestProperty("Authorization", "Bearer $jwt")
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) } }
            val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            c.disconnect()
            if (text.isEmpty()) null else JSONObject(text)
        } catch (_: Exception) { null }
    }

    suspend fun sendCode(roleId: Long, zoneId: Long): Boolean {
        val j = req("POST", "/user/auth/send-vc", JSONObject().put("role_id", roleId).put("zone_id", zoneId)) ?: return false
        return j.optInt("code", -1) == 0
    }

    suspend fun login(roleId: Long, zoneId: Long, vc: Long): Boolean {
        val j = req("POST", "/user/auth/login", JSONObject().put("role_id", roleId).put("zone_id", zoneId).put("vc", vc)) ?: return false
        val token = j.optJSONObject("data")?.let { it.optString("jwt").ifEmpty { it.optString("token") } }
        return if (!token.isNullOrEmpty()) { jwt = token; prefs.edit().putString("jwt", token).putString("role", "$roleId:$zoneId").apply(); true } else false
    }

    suspend fun info(): JSONObject? = req("GET", "/user/info?lang=ru", auth = true)?.optJSONObject("data")
    suspend fun season(): List<Int> {
        val arr = req("GET", "/user/season?lang=ru", auth = true)?.optJSONObject("data")?.optJSONArray("sids") ?: return emptyList()
        return (0 until arr.length()).map { arr.getInt(it) }
    }
    suspend fun frequentHeroes(sid: Int): List<PoolEntry> {
        val data = req("GET", "/user/heroes/frequent?sid=$sid&limit=15&lang=ru", auth = true)?.optJSONObject("data") ?: return emptyList()
        val arr = data.optJSONArray("list") ?: data.optJSONArray("heroes") ?: data.optJSONArray("records") ?: return emptyList()
        return (0 until arr.length()).mapNotNull {
            val o = arr.getJSONObject(it); val ent = o.optJSONObject("hid_e")
            val id = if (o.has("hid")) o.optInt("hid") else ent?.optInt("id") ?: 0
            if (id == 0) null else PoolEntry(id.toString(), o.optInt("tc", 0), o.optInt("wc", 0))
        }
    }
    fun logout() { jwt = null; prefs.edit().remove("jwt").apply() }
}
