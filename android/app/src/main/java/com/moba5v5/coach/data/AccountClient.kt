package com.moba5v5.coach.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Аккаунт Moonton: вход по внутриигровому коду → JWT → ВСЕ параметры аккаунта.
// Эндпоинты: info, stats, season, heroes/frequent, matches, matches/{bid},
// matches/hero/{hid}, friends, privacy/settings. Порт core/account.js.
// ВАЖНО: API не отдаёт список купленных героев — «купленные» ведутся вручную
// (+ автопосев из частых героев) и хранятся локально.
class AccountClient(private val ctx: Context) {
    private val base = "https://arena.rone.dev/api"
    private val prefs = ctx.getSharedPreferences("coach_account", Context.MODE_PRIVATE)
    var jwt: String? = prefs.getString("jwt", null)
    val connected: Boolean get() = !jwt.isNullOrEmpty()

    private suspend fun req(method: String, path: String, body: JSONObject? = null, auth: Boolean = false, params: Map<String, String> = emptyMap()): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val qs = if (params.isEmpty()) "?lang=ru" else "?" + (mapOf("lang" to "ru") + params).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            val url = if (method == "GET") "$base$path$qs" else "$base$path"
            val c = URL(url).openConnection() as HttpURLConnection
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

    private suspend fun data(path: String, params: Map<String, String> = emptyMap()): JSONObject? =
        req("GET", path, auth = true, params = params)?.optJSONObject("data")

    suspend fun info(): JSONObject? = data("/user/info")
    suspend fun stats(): JSONObject? = data("/user/stats")
    suspend fun season(): List<Int> {
        val arr = data("/user/season")?.optJSONArray("sids") ?: return emptyList()
        return (0 until arr.length()).map { arr.getInt(it) }
    }
    suspend fun frequentRaw(sid: Int, limit: Int = 15): JSONObject? = data("/user/heroes/frequent", mapOf("sid" to sid.toString(), "limit" to limit.toString()))
    suspend fun frequentHeroes(sid: Int): List<PoolEntry> {
        val d = frequentRaw(sid) ?: return emptyList()
        val arr = d.optJSONArray("result") ?: d.optJSONArray("list") ?: d.optJSONArray("heroes") ?: d.optJSONArray("records") ?: return emptyList()
        return (0 until arr.length()).mapNotNull {
            val o = arr.getJSONObject(it); val ent = o.optJSONObject("hid_e")
            val id = if (o.has("hid")) o.optInt("hid") else ent?.optInt("id") ?: 0
            if (id == 0) null else PoolEntry(id.toString(), o.optInt("tc", 0), o.optInt("wc", 0))
        }
    }
    suspend fun matchesRaw(sid: Int, limit: Int = 10): JSONObject? = data("/user/matches", mapOf("sid" to sid.toString(), "limit" to limit.toString()))
    suspend fun matchDetails(bid: String): JSONArray? = data("/user/matches/$bid")?.optJSONArray("result")
    suspend fun matchesByHero(heroId: String, sid: Int?): JSONObject? = data("/user/matches/hero/$heroId", if (sid != null) mapOf("sid" to sid.toString()) else emptyMap())
    suspend fun friends(): JSONObject? = data("/user/friends")
    suspend fun privacy(): JSONObject? = data("/user/privacy/settings")
    suspend fun raw(path: String, params: Map<String, String> = emptyMap()): JSONObject? = req("GET", path, auth = true, params = params)

    // Полный дашборд: все параметры аккаунта, каждый эндпоинт независимо (ошибка одного не ломает остальные).
    suspend fun dashboard(): AccountDashboard = coroutineScope {
        val sids = season()
        val sid = sids.lastOrNull() ?: sids.firstOrNull()
        val info = async { info() }
        val stats = async { stats() }
        val frequent = async { if (sid != null) frequentRaw(sid) else null }
        val matches = async { if (sid != null) matchesRaw(sid) else null }
        val friends = async { friends() }
        val privacy = async { privacy() }
        AccountDashboard(sid, sids, info.await(), stats.await(), frequent.await(), matches.await(), friends.await(), privacy.await())
    }

    // ---- Купленные герои (API покупок не отдаёт → ручные отметки + посев из пула) ----
    fun ownedIds(): Set<String>? {
        val s = prefs.getString("owned", null) ?: return null
        return s.split(",").filter { it.isNotEmpty() }.toSet()
    }
    fun setOwned(ids: Set<String>?) {
        prefs.edit().apply { if (ids == null) remove("owned") else putString("owned", ids.joinToString(",")) }.apply()
    }
    fun toggleOwned(id: String): Set<String> {
        val s = (ownedIds() ?: emptySet()).toMutableSet()
        if (!s.add(id)) s.remove(id)
        setOwned(s)
        return s
    }
    fun seedOwnedFromPool(pool: List<PoolEntry>) {
        if (pool.isEmpty()) return
        setOwned((ownedIds() ?: emptySet()) + pool.map { it.id })
    }

    fun logout() { jwt = null; prefs.edit().remove("jwt").apply() }
}
