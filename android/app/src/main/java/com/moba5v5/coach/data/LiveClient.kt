package com.moba5v5.coach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Клиент официального API Moonton (через открытый прокси Rone Arena, CORS *).
class LiveClient {
    var rank = "mythic"
    var days = "7"
    var lang = "ru"
    private val base = "https://arena.rone.dev/api"

    private suspend fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val all = mapOf("lang" to lang) + params
            val qs = all.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            val c = URL("$base$path?$qs").openConnection() as HttpURLConnection
            c.connectTimeout = 12000; c.readTimeout = 12000; c.requestMethod = "GET"
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode != 200) { c.disconnect(); return@withContext null }
            val text = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            JSONObject(text)
        } catch (_: Exception) { null }
    }

    private fun recData(j: JSONObject?): List<JSONObject> {
        val arr = j?.optJSONObject("data")?.optJSONArray("records") ?: return emptyList()
        return (0 until arr.length()).map { val r = arr.getJSONObject(it); r.optJSONObject("data") ?: r }
    }
    private fun JSONArray.strs(): List<String> = (0 until length()).map { getString(it) }
    private fun mapRole(t: String?): String? { val s = (t ?: "").lowercase(); return listOf("tank", "support", "fighter", "assassin", "mage", "marksman").firstOrNull { s.contains(it) } }
    private fun mapLane(t: String?): String? {
        val s = (t ?: "").lowercase()
        return when { s.contains("roam") -> "roam"; s.contains("mid") -> "mid"; s.contains("gold") -> "gold"; s.contains("exp") -> "exp"; s.contains("jung") -> "jungle"; else -> null }
    }
    private fun cms(arr: JSONArray?): List<JSONObject> = arr?.let { a -> (0 until a.length()).mapNotNull { val o = a.optJSONObject(it); o?.optJSONObject("data") } } ?: emptyList()

    suspend fun catalog(): List<Hero> = recData(get("/heroes/positions", mapOf("size" to "200"))).mapNotNull { d ->
        val hd = d.optJSONObject("hero")?.optJSONObject("data") ?: return@mapNotNull null
        val id = d.optInt("hero_id", 0); if (id == 0) return@mapNotNull null
        val name = hd.optString("name"); if (name.isEmpty()) return@mapNotNull null
        val roles = cms(hd.optJSONArray("sortid")).mapNotNull { mapRole(it.optString("sort_title")) }.ifEmpty { listOf("fighter") }
        val lanes = cms(hd.optJSONArray("roadsort")).mapNotNull { mapLane(it.optString("road_sort_title")) }.distinct()
        Hero(id.toString(), name, name, roles, lanes, hd.optString("smallmap", hd.optString("head")))
    }

    suspend fun stats(): Map<String, Stat> {
        val out = HashMap<String, Stat>()
        for (d in recData(get("/heroes/rank", mapOf("days" to days, "rank" to rank, "sort_field" to "win_rate", "sort_order" to "desc", "size" to "200")))) {
            val id = d.optInt("main_heroid", 0); if (id == 0) continue
            out[id.toString()] = Stat(d.optDouble("main_hero_win_rate", 0.0), d.optDouble("main_hero_appearance_rate", 0.0), d.optDouble("main_hero_ban_rate", 0.0))
        }
        return out
    }

    suspend fun items(): Map<String, Item> {
        val out = HashMap<String, Item>()
        for (d in recData(get("/academy/equipment/expanded", mapOf("size" to "200")))) {
            val id = d.optInt("equipid", 0); if (id == 0) continue
            val text = d.optString("equiptips") + " " + d.optString("equipskilldesc") + " " + d.optString("equipskill1")
            val nm = d.optString("equipname")
            out[id.toString()] = Item(id.toString(), nm, RuTranslator.name(nm, RuNames.ITEMS), d.optString("equiptypename").lowercase(), d.optString("equipicon"), parseItemEffects(text))
        }
        return out
    }

    suspend fun counters(heroId: String): List<CounterEntry> {
        val d = recData(get("/heroes/$heroId/counters", mapOf("days" to days, "rank" to rank, "size" to "200"))).firstOrNull() ?: return emptyList()
        val all = ArrayList<JSONObject>()
        d.optJSONArray("sub_hero")?.let { a -> for (i in 0 until a.length()) all.add(a.getJSONObject(i)) }
        d.optJSONArray("sub_hero_last")?.let { a -> for (i in 0 until a.length()) all.add(a.getJSONObject(i)) }
        return all.mapNotNull { val id = it.optInt("heroid", 0); if (id == 0) null else CounterEntry(id.toString(), it.optDouble("increase_win_rate", 0.0)) }
    }

    suspend fun builds(heroId: String, lane: String): List<LiveBuild> {
        val d = recData(get("/academy/heroes/$heroId/builds", mapOf("lane" to lane, "rank" to rank, "size" to "10"))).firstOrNull() ?: return emptyList()
        val arr = d.optJSONArray("build") ?: return emptyList()
        return (0 until arr.length()).mapNotNull {
            val b = arr.getJSONObject(it)
            val eq = b.optJSONArray("equipid")?.let { a -> (0 until a.length()).map { i -> a.getInt(i).toString() } } ?: emptyList()
            if (eq.isEmpty()) null else {
                val emData = b.optJSONObject("emblem")?.optJSONObject("data")
                val bsData = b.optJSONObject("battleskill")?.optJSONObject("data")?.optJSONObject("__data")
                val talents = b.optJSONArray("new_rune_skill")?.let { a -> (0 until a.length()).map { i -> a.get(i).toString() } } ?: emptyList()
                LiveBuild(
                    eq, b.optDouble("build_win_rate", 0.0), b.optDouble("build_pick_rate", 0.0),
                    RuTranslator.nameOrNull(emData?.optString("emblemname")?.ifEmpty { emData.optJSONObject("emblemattr")?.optString("emblemname") }, RuNames.EMBLEMS),
                    RuTranslator.nameOrNull(bsData?.optString("skillname"), RuNames.SPELLS),
                    emData?.optString("emblemid")?.ifEmpty { b.optString("runeid") } ?: "",
                    talents,
                    emData?.optString("attriicon") ?: "",
                    bsData?.optString("skillicon") ?: ""
                )
            }
        }
    }

    // Каталог эмблем/талантов: id → имя/описание (вкладка «Подготовка»).
    suspend fun emblems(): Map<String, Emblem> {
        val out = HashMap<String, Emblem>()
        for (d in recData(get("/academy/emblems", mapOf("size" to "200")))) {
            val sk = d.optJSONObject("emblemskill") ?: d
            // Ключ — giftid (его отдаёт new_rune_skill в сборках), tier = gifttiers (слот 1/2/3).
            val id = d.optString("giftid").ifEmpty { sk.optString("skillid") }
            if (id.isEmpty()) continue
            val tName = sk.optString("skillname").ifEmpty { d.optString("emblemname") }
            val tDesc = sk.optString("skilldesc").ifEmpty { sk.optString("skilldesc_text") }
            out[id] = Emblem(id, RuTranslator.name(tName, RuNames.TALENTS),
                RuTranslator.translate(tDesc),
                sk.optString("skillicon"), d.optInt("gifttiers", 0))
        }
        return out
    }

    companion object {
        // Парсер эффектов предметов из живых описаний (EN+RU). Без зашитых статов.
        fun parseItemEffects(text: String): List<String> {
            val e = LinkedHashSet<String>()
            fun has(p: String) = Regex(p, RegexOption.IGNORE_CASE).containsMatchIn(text)
            if (has("lifebane|heal\\w*\\s*(reduc|effect)|reduc\\w*[^.]{0,30}(heal|regen|lifesteal)|снижа\\w*[^.]{0,30}(лечен|исцелен|реген|вамп)")) e.add("antiheal")
            if (has("physical defense|физическ\\w* защит|броня")) e.add("armor")
            if (has("magic defense|магическ\\w* защит|magic resist")) e.add("magicDef")
            if (has("physical pen|пробивани\\w* брон|физ\\w* проб")) e.add("physPen")
            if (has("magic pen|маг\\w* проб")) e.add("magicPen")
            if (has("%\\s*(of\\s*)?(max\\s*)?hp|%\\s*от\\s*(макс\\s*)?hp")) e.add("percentHP")
            if (has("true damage|истинн\\w* урон")) e.add("trueDamage")
            if (has("immune[^.]{0,20}physical|physical[^.]{0,20}immune|иммунитет[^.]{0,20}физ")) e.add("physImmunity")
            if (has("magic[^.]{0,15}shield|shield[^.]{0,25}magic|щит[^.]{0,20}маг")) e.add("magicShield")
            if (has("resurrect|revive|воскреш")) e.add("revive")
            if (has("stasis|стазис|замороз")) e.add("stasis")
            if (has("tenacity|стойкост|сокращ\\w*[^.]{0,15}контрол")) e.add("tenacity")
            if (has("slow|замедл")) e.add("slow")
            if (has("crit chance|шанс\\w* крит|крит\\w* шанс")) e.add("crit")
            if (has("attack speed|скорост\\w* атак")) e.add("attackSpeed")
            if (has("physical attack|физическ\\w* атак")) e.add("physAtk")
            if (has("magic power|магическ\\w* сил|маг\\w* атак")) e.add("magicPower")
            if (has("\\+\\s*\\d+\\s*hp|health|здоровь")) e.add("hp")
            if (has("cooldown|cd reduction|перезаряд")) e.add("cdr")
            if (has("spell vamp|спелл\\w* вамп|маг\\w* вамп")) e.add("spellVamp")
            if (has("lifesteal|life steal|вампиризм|физ\\w* вамп")) e.add("lifesteal")
            if (has("mana|мана")) e.add("mana")
            if (has("movement speed|скорост\\w* движ")) e.add("moveSpeed")
            return e.toList()
        }
    }
}
