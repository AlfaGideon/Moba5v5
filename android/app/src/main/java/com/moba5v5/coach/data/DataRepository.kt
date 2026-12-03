package com.moba5v5.coach.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Репозиторий: механики (traits/rules) из assets + живые данные (или офлайн-снимок).
class DataRepository(private val ctx: Context) {
    var traits: Map<String, HeroTrait> = emptyMap()
    lateinit var rules: Rules
    var catalog: List<Hero> = emptyList()
    var stats: Map<String, Stat> = emptyMap()
    var items: Map<String, Item> = emptyMap()
    var online: Boolean = false
    var rank: String = "mythic"
    private val traitIndex = HashMap<String, HeroTrait>()
    private val live = LiveClient()

    private fun asset(path: String): String = ctx.assets.open(path).bufferedReader().use { it.readText() }
    private fun JSONArray.strs(): List<String> = (0 until length()).map { getString(it) }

    fun loadLocal() {
        // traits
        val th = JSONObject(asset("data/traits.json")).getJSONObject("heroes")
        val tmap = HashMap<String, HeroTrait>()
        for (key in th.keys()) {
            val h = th.getJSONObject(key)
            val t = HeroTrait(
                name = h.optString("name"), ru = h.optString("ru"), dmg = h.optString("dmg", "phys"),
                scaling = h.optJSONArray("scaling")?.strs() ?: emptyList(),
                traits = h.optJSONArray("traits")?.strs() ?: emptyList()
            )
            tmap[key] = t
            if (t.name.isNotEmpty()) traitIndex[norm(t.name)] = t
            if (t.ru.isNotEmpty()) traitIndex[norm(t.ru)] = t
        }
        traits = tmap
        // rules
        val r = JSONObject(asset("data/rules.json"))
        fun laws(arr: JSONArray?): List<CounterLaw> = arr?.let { a ->
            (0 until a.length()).map { val o = a.getJSONObject(it); CounterLaw(o.getString("a"), o.getString("b"), o.getDouble("w"), o.optString("why")) }
        } ?: emptyList()
        val ien = HashMap<String, EffectMap>()
        val ieno = r.optJSONObject("itemEffectNeeds")
        if (ieno != null) for (k in ieno.keys()) {
            val o = ieno.getJSONObject(k)
            ien[k] = EffectMap(o.optString("need", null), o.optString("scaling", null), o.optString("why", null))
        }
        rules = Rules(laws(r.optJSONArray("counterLaws")), laws(r.optJSONArray("synergyLaws")), ien)
        // офлайн-снимок как fallback
        loadSnapshot()
    }

    private fun loadSnapshot() {
        try {
            val s = JSONObject(asset("data/snapshot.json"))
            val cat = s.getJSONArray("catalog")
            catalog = (0 until cat.length()).map { val o = cat.getJSONObject(it)
                Hero(o.getString("id"), o.optString("name"), o.optString("ru"), o.optJSONArray("roles")?.strs() ?: listOf("fighter"), o.optJSONArray("lanes")?.strs() ?: emptyList(), o.optString("head"))
            }
            val st = s.getJSONObject("stats"); val stm = HashMap<String, Stat>()
            for (k in st.keys()) { val o = st.getJSONObject(k); stm[k] = Stat(o.optDouble("win", 0.5), o.optDouble("pick", 0.0), o.optDouble("ban", 0.0)) }
            stats = stm
            val it = s.getJSONObject("items"); val itm = HashMap<String, Item>()
            for (k in it.keys()) { val o = it.getJSONObject(k); itm[k] = Item(o.getString("id"), o.optString("name"), o.optString("ru"), o.optString("type"), o.optString("icon"), o.optJSONArray("effects")?.strs() ?: emptyList()) }
            items = itm
            online = false
        } catch (_: Exception) {}
    }

    suspend fun refreshLive() {
        try {
            live.rank = rank
            val cat = live.catalog()
            if (cat.isNotEmpty()) {
                catalog = cat; stats = live.stats(); items = live.items(); online = true
            }
        } catch (_: Exception) { /* остаёмся на снимке */ }
    }

    suspend fun counters(heroId: String): List<CounterEntry> = try { live.counters(heroId) } catch (_: Exception) { emptyList() }
    suspend fun builds(heroId: String, lane: String): List<LiveBuild> = try { live.builds(heroId, lane) } catch (_: Exception) { emptyList() }
    private var emblemsCache: Map<String, Emblem>? = null
    suspend fun emblems(): Map<String, Emblem> {
        if (emblemsCache == null) emblemsCache = try { live.emblems() } catch (_: Exception) { emptyMap() }
        return emblemsCache ?: emptyMap()
    }

    fun byId(id: String): Hero? = catalog.firstOrNull { it.id == id }
    fun traitsFor(hero: Hero?): HeroTrait? = hero?.let { traitIndex[norm(it.name)] ?: traitIndex[norm(it.ru)] }

    fun effectiveKit(hero: Hero?): Kit {
        val t = traitsFor(hero)
        if (t != null) return Kit(t.dmg, t.traits, t.scaling, true, t.ru.ifEmpty { t.name })
        val role = hero?.roles?.firstOrNull() ?: "fighter"
        val avg = ROLE_AVG[role] ?: ROLE_AVG.getValue("fighter")
        return Kit(avg.dmg, avg.traits, avg.scaling, false, hero?.ru?.ifEmpty { hero.name } ?: "?")
    }

    companion object {
        fun norm(s: String?): String = (s ?: "").lowercase().replace(Regex("[\\s.'’\\-&:]"), "")
        private data class Avg(val dmg: String, val traits: List<String>, val scaling: List<String>)
        private val ROLE_AVG = mapOf(
            "tank" to Avg("phys", listOf("tanky", "cc", "melee"), listOf("hp", "cdr")),
            "support" to Avg("magic", listOf("heal", "immobile", "squishy"), listOf("magicPower", "cdr", "mana")),
            "fighter" to Avg("phys", listOf("melee", "sustain"), listOf("physAtk", "hp")),
            "assassin" to Avg("phys", listOf("burst", "dash", "melee", "squishy"), listOf("physAtk", "cdr")),
            "mage" to Avg("magic", listOf("burst", "squishy", "ranged"), listOf("magicPower", "cdr", "mana")),
            "marksman" to Avg("phys", listOf("ranged", "squishy", "projectile", "lategame"), listOf("physAtk", "crit", "attackSpeed"))
        )
    }
}
