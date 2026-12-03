package com.moba5v5.coach.engine

import com.moba5v5.coach.data.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// Слой 3: решатель. Порт core/engine.js. Чистые вычисления из механик + живых данных.
class CoachEngine(private val repo: DataRepository) {

    fun matchup(a: Kit, b: Kit): Pair<Double, List<String>> {
        var score = 0.0; val reasons = ArrayList<String>()
        for (law in repo.rules.counterLaws) {
            if (a.traits.contains(law.a) && b.traits.contains(law.b)) { score += law.w; reasons.add("${law.why} (${law.a}→${law.b})") }
        }
        return score to reasons
    }

    fun threatProfile(enemies: List<Hero>): ThreatProfile {
        val tags = HashMap<String, Int>(); val dmg = HashMap<String, Int>(); val heal = ArrayList<String>(); val heroes = ArrayList<Pair<Hero, Kit>>()
        for (e in enemies) {
            val kit = repo.effectiveKit(e); heroes.add(e to kit)
            for (t in kit.traits) tags[t] = (tags[t] ?: 0) + 1
            dmg[kit.dmg] = (dmg[kit.dmg] ?: 0) + 1
            if (kit.traits.any { it in listOf("heal", "regen", "lifesteal", "spellvamp", "sustain") }) heal.add(kit.label)
        }
        return ThreatProfile(tags, dmg, heal, heroes)
    }

    fun computeNeeds(p: ThreatProfile, gs: GameState): Map<String, Need> {
        val needs = LinkedHashMap<String, Need>()
        fun tagCount(vararg ts: String) = ts.sumOf { p.tags[it] ?: 0 }
        fun add(k: String, i: Int, why: String) { needs[k] = Need(min(3, i), why) }
        val healScore = tagCount("heal", "regen", "lifesteal", "spellvamp", "sustain")
        val strongHeal = p.heroes.count { it.second.traits.contains("heal") }
        if (healScore >= 2 || strongHeal >= 1) add("antiHeal", if (strongHeal >= 1) 3 else min(3, healScore), "лечение врага: ${p.healSources.joinToString(", ")}")
        val phys = p.dmg["phys"] ?: 0; val magic = p.dmg["magic"] ?: 0
        if (phys >= 3) add("armor", phys - 1, "$phys источника физ. урона")
        if (magic >= 3) add("magicDef", magic - 1, "$magic источника маг. урона")
        val tanky = tagCount("tanky")
        if (tanky >= 2) { add("physPen", tanky, "$tanky танка/жирных цели"); add("magicPen", tanky, "$tanky жирных цели"); add("tankKill", tanky, "много брони/щитов") }
        val burst = tagCount("burst")
        if (burst >= 3) add("burstSurvive", burst - 1, "много бурста")
        val cc = tagCount("cc", "suppression")
        if (cc >= 3) add("tenacity", cc - 1, "много контроля")
        val physBurst = p.heroes.count { it.second.traits.contains("burst") && it.second.dmg == "phys" }
        val magicBurst = p.heroes.count { it.second.traits.contains("burst") && it.second.dmg == "magic" }
        if (physBurst >= 2) add("physImmunity", physBurst, "физ. бурст-дайв")
        if (magicBurst >= 2) add("magicSurvive", magicBurst, "маг. бурст")
        if (gs.minute >= 14) add("lateSurvive", 2, "лейт-гейм")
        if (gs.fedEnemy != null) {
            val fed = p.heroes.firstOrNull { it.first.id == gs.fedEnemy }
            if (fed != null) {
                if (fed.second.dmg == "phys") add("armor", 3, "${fed.second.label} раскормлен(а)")
                if (fed.second.dmg == "magic") add("magicDef", 3, "${fed.second.label} раскормлен(а)")
                if (fed.second.traits.contains("burst")) add("burstSurvive", 3, "${fed.second.label} бурстит")
            }
        }
        return needs
    }

    fun counterSuggestions(lanes: List<String>, enemies: List<Hero>, allies: List<Hero>, counters: Map<String, List<CounterEntry>>, pool: List<PoolEntry>, owned: Set<String>? = null, ownedOnly: Boolean = false): List<Suggestion> {
        val enemyKits = enemies.map { it to repo.effectiveKit(it) }
        val allyKits = allies.map { it to repo.effectiveKit(it) }
        val wrs = repo.stats.values.map { it.win }.filter { it > 0 }
        val mean = if (wrs.isNotEmpty()) wrs.average() else 0.5
        val sd = if (wrs.isNotEmpty()) sqrt(wrs.sumOf { (it - mean) * (it - mean) } / wrs.size).let { if (it == 0.0) 0.03 else it } else 0.03
        val poolMap = pool.associateBy { it.id }
        val generalist = lanes.isEmpty() || lanes.contains("all")
        val out = ArrayList<Suggestion>()
        for (c in repo.catalog) {
            if (!generalist && c.lanes.isNotEmpty() && c.lanes.none { it in lanes }) continue
            if (enemies.any { it.id == c.id } || allies.any { it.id == c.id }) continue
            val isOwned = owned?.contains(c.id) ?: true
            if (owned != null && ownedOnly && !isOwned) continue
            val kit = repo.effectiveKit(c)
            var mech = 0.0; var live = 0.0; var syn = 0.0; val reasons = ArrayList<String>()
            for ((e, ek) in enemyKits) {
                val fwd = matchup(kit, ek); val back = matchup(ek, kit)
                mech += fwd.first - back.first
                if (fwd.first > back.first && fwd.second.isNotEmpty()) reasons.add("против ${ek.label}: ${fwd.second[0]}")
                val hit = counters[e.id]?.filter { it.inc < 0 }?.firstOrNull { it.id == c.id }
                if (hit != null) { live += abs(hit.inc); reasons.add("по данным Moonton контрит ${ek.label} (+${"%.1f".format(abs(hit.inc) * 100)}% WR)") }
            }
            for ((al, ak) in allyKits) for (law in repo.rules.synergyLaws) {
                if ((kit.traits.contains(law.a) && ak.traits.contains(law.b)) || (kit.traits.contains(law.b) && ak.traits.contains(law.a))) {
                    syn += law.w; if (syn <= 2) reasons.add("синергия с ${ak.label}: ${law.why}")
                }
            }
            val s = repo.stats[c.id]
            val meta = if (sd != 0.0) ((s?.win ?: mean) - mean) / sd else 0.0
            if ((s?.win ?: 0.0) > 0.52) reasons.add("винрейт ${"%.1f".format((s!!.win) * 100)}% в текущем патче")
            if (!kit.known) reasons.add("новый герой — оценка по живым данным")
            var poolBonus = 0.0
            val mine = poolMap[c.id]
            if (mine != null) {
                val myWr = if (mine.tc > 0) mine.wc.toDouble() / mine.tc else 0.5
                poolBonus = 1 + max(0.0, myWr - 0.5) * 4 + min(1.0, mine.tc / 50.0)
                reasons.add(0, "из твоего пула: ${mine.tc} матчей, WR ${"%.0f".format(myWr * 100)}%")
            }
            var score = mech + 40 * live + 2.0 * meta + 0.8 * syn + 2.5 * poolBonus
            if (owned != null && !isOwned) { score -= 6.0; reasons.add("не куплен — нужно купить") }
            out.add(Suggestion(c, score, reasons.take(4), isOwned))
        }
        return out.sortedByDescending { it.score }
    }

    fun banSuggestions(lanes: List<String>): List<Suggestion> {
        val generalist = lanes.isEmpty() || lanes.contains("all")
        val laneKits = repo.catalog.filter { generalist || it.lanes.any { l -> l in lanes } }.map { repo.effectiveKit(it) }
        val wrs = repo.stats.values.map { it.win }.filter { it > 0 }
        val mean = if (wrs.isNotEmpty()) wrs.average() else 0.5
        val out = ArrayList<Suggestion>()
        for (h in repo.catalog) {
            val kit = repo.effectiveKit(h); val s = repo.stats[h.id]
            val metaStrength = max(0.0, (s?.win ?: mean) - 0.5) * 100 + (s?.ban ?: 0.0) * 40
            var pressure = 0.0; val pr = ArrayList<String>()
            for (lk in laneKits) { val m = matchup(kit, lk); pressure += m.first; if (m.first >= 3 && pr.size < 2) pr.add("${m.second.firstOrNull() ?: ""} против ${lk.label}") }
            pressure = if (laneKits.isNotEmpty()) pressure / laneKits.size else 0.0
            val score = metaStrength * 0.6 + pressure * 2.0 + (s?.ban ?: 0.0) * 30
            val reasons = ArrayList<String>()
            if ((s?.ban ?: 0.0) > 0.15) reasons.add("банят в ${"%.0f".format((s!!.ban) * 100)}% матчей")
            if ((s?.win ?: 0.0) > 0.52) reasons.add("винрейт ${"%.1f".format((s!!.win) * 100)}%")
            reasons.addAll(pr); if (reasons.isEmpty()) reasons.add("сильный универсальный пик")
            out.add(Suggestion(h, score, reasons.take(3)))
        }
        return out.sortedByDescending { it.score }
    }

    // ---- Сборка под матч ----
    private fun needEffect(need: String): String = when (need) {
        "antiHeal" -> "antiheal"; "armor" -> "armor"; "magicDef" -> "magicDef"; "physPen" -> "physPen"; "magicPen" -> "magicPen"
        "tankKill" -> "percentHP"; "physImmunity" -> "physImmunity"; "magicSurvive" -> "magicShield"; "tenacity" -> "tenacity"
        "burstSurvive" -> "stasis"; "lateSurvive" -> "revive"; "kite" -> "slow"; else -> need
    }
    private fun fitsHero(item: Item, kit: Kit): Boolean {
        val e = item.effects; val t = item.type.lowercase()
        if (kit.dmg == "phys" && (t.contains("magic") || e.contains("magicPower") || e.contains("magicPen"))) return false
        if (kit.dmg == "magic" && (e.contains("physAtk") || e.contains("crit") || e.contains("physPen") || e.contains("lifesteal"))) return false
        return true
    }
    private fun itemValue(item: Item?, kit: Kit, needs: Map<String, Need>): Double {
        if (item == null) return -999.0
        var v = 0.0
        for (e in item.effects) {
            val m = repo.rules.itemEffectNeeds[e] ?: continue
            if (m.need != null && needs[m.need] != null) v += 3 * needs[m.need]!!.intensity
            if (m.scaling != null && kit.scaling.contains(m.scaling)) v += 2
        }
        if (!fitsHero(item, kit)) v -= 10
        return v
    }
    private fun isBoots(item: Item?): Boolean {
        if (item == null) return false
        val t = item.type.lowercase()
        return t.contains("movement") || t.contains("roam") || t.contains("jungle") || Regex("boots|ботинк", RegexOption.IGNORE_CASE).containsMatchIn(item.name)
    }
    private fun coreFromScaling(kit: Kit): List<String> {
        fun coreScore(it: Item): Double { var v = 0.0; for (e in it.effects) { val m = repo.rules.itemEffectNeeds[e]; if (m?.scaling != null && kit.scaling.contains(m.scaling)) v += 3 }; if (!fitsHero(it, kit)) v -= 20; return v }
        val all = repo.items.values.toList()
        val boots = all.filter { isBoots(it) }.maxByOrNull { coreScore(it) }
        val dmg = all.filter { !isBoots(it) && fitsHero(it, kit) }.sortedByDescending { coreScore(it) }
        val out = ArrayList<String>(); if (boots != null) out.add(boots.id)
        for (it in dmg) { if (out.size >= 3) break; out.add(it.id) }
        return out
    }
    private fun pickItemForNeed(need: String, kit: Kit, current: List<String>): Item? {
        val eff = needEffect(need)
        return repo.items.values.filter { it.effects.contains(eff) && fitsHero(it, kit) && !current.contains(it.id) }
            .maxByOrNull { itemValue(it, kit, mapOf(need to Need(3, ""))) }
    }

    fun solveBuild(myHero: Hero, enemies: List<Hero>, gs: GameState, liveBuilds: List<LiveBuild>): BuildResult {
        val kit = repo.effectiveKit(myHero)
        val profile = threatProfile(enemies)
        val needs = computeNeeds(profile, gs)
        val reasons = HashMap<String, String>()
        val base = liveBuilds.maxByOrNull { it.pick }
        var build = ArrayList<String>(base?.equipid?.filter { repo.items.containsKey(it) } ?: emptyList())
        if (base != null) build.forEachIndexed { i, id -> reasons[id] = if (i < 3) "ядро топ-сборки патча${if (base.win > 0) " (WR ${"%.0f".format(base.win * 100)}%)" else ""}" else "топ-сборка патча" }
        if (build.isEmpty()) { build = ArrayList(coreFromScaling(kit)); build.forEachIndexed { i, id -> reasons[id] = if (i == 0) "ботинки под угрозы" else "ядро по скейлу героя" } }

        val covered = HashSet<String>()
        build.filter { !isBoots(repo.items[it]) }.forEach { id ->
            val effs = repo.items[id]?.effects ?: emptyList()
            val survival = effs.contains("revive") || effs.contains("stasis")
            effs.forEach { e -> if (!(survival && (e == "armor" || e == "magicDef"))) covered.add(e) }
        }
        val flexStart = min(3, build.size)
        for ((need, info) in needs.entries.sortedByDescending { it.value.intensity }) {
            if (covered.contains(needEffect(need))) continue
            val cand = pickItemForNeed(need, kit, build) ?: continue
            if (build.size < 6) build.add(cand.id)
            else {
                var worstIdx = flexStart; var worstVal = Double.MAX_VALUE
                for (i in flexStart until build.size) { val v = itemValue(repo.items[build[i]], kit, needs); if (v < worstVal) { worstVal = v; worstIdx = i } }
                build[worstIdx] = cand.id
            }
            covered.add(needEffect(need)); reasons[cand.id] = "${info.why} → ${repo.items[cand.id]?.ru ?: cand.id}"
        }
        while (build.size < 6) {
            val cand = repo.items.values.filter { fitsHero(it, kit) && !build.contains(it.id) && !isBoots(it) }.maxByOrNull { itemValue(it, kit, needs) } ?: break
            build.add(cand.id); reasons[cand.id] = "добор по скейлу героя"
        }
        // порядок покупки
        fun rank(id: String): Int {
            val it = repo.items[id] ?: return 50; val t = it.type.lowercase(); val e = it.effects
            if (isBoots(it)) return 0
            if (kit.traits.contains("earlygame") && (e.contains("physAtk") || e.contains("magicPower"))) return 1
            if (e.contains("armor") || e.contains("magicDef") || e.contains("hp")) return if (gs.goldDiff < 0) 2 else 4
            if (e.contains("revive") || e.contains("stasis")) return 5
            return 3
        }
        build = ArrayList(build.sortedBy { rank(it) }.distinct().take(6))
        val entries = build.map { BuildEntry(repo.items[it], reasons[it] ?: "") }
        return BuildResult(entries, base?.spell, base?.emblem, needs, if (base != null) "live" else "computed")
    }

    // ---- Подготовка ДО матча: эмблема, таланты, заклинание, ядро (порт core/index.js prep) ----
    suspend fun prep(heroId: String): PrepResult? {
        val hero = repo.byId(heroId) ?: return null
        val lane = hero.lanes.firstOrNull() ?: "gold"
        val top = repo.builds(heroId, lane).maxByOrNull { it.pick }
        val emblems = repo.emblems()
        val talents = (top?.talents ?: emptyList()).map { emblems[it]?.name ?: "талант $it" }
        var items = (top?.equipid ?: emptyList()).mapNotNull { repo.items[it] }
        if (items.isEmpty()) items = solveBuild(hero, emptyList(), GameState(), emptyList()).items.mapNotNull { it.item }.take(4)
        return PrepResult(hero, lane, if (top != null) "live" else "computed", top?.emblem, top?.spell, top?.win ?: 0.0, talents, items)
    }

    // ---- ФАН-сборки: необычные, но рабочие под комбинации (порт core/fun.js) ----
    private data class FunTheme(val id: String, val emoji: String, val title: String, val requires: List<String>, val dmg: String?, val focus: List<String>, val boots: String, val spell: String, val desc: String, val viability: String, val against: String, val funRating: Int)
    private val funThemes = listOf(
        FunTheme("drain_roam", "🧛", "Дренаж-роум («роум на лечение»)", listOf("sustain", "regen", "lifesteal", "spellvamp", "melee"), null,
            listOf("lifesteal", "spellVamp", "hp", "armor", "magicDef", "revive"), "roam", "Aegis / Revitalize",
            "Ты не лечишь союзников, но тебя невозможно убить: тянешь урон и живёшь за счёт вампиризма и регена.",
            "Когда команде нужен неубиваемый фронтлайн и сустейн, а хилера нет.", "поук-компы и затяжные файты", 4),
        FunTheme("damage_tank", "💥", "Танк в урон", listOf("tanky"), null,
            listOf("physAtk", "magicPower", "physPen", "magicPen", "crit", "burst"), "movement", "Execute / Flicker",
            "Танк, который внезапно ваншотит. Контроль есть, а урон — сюрприз для врага.",
            "Когда в команде уже есть фронтлайн и контроль, и ты хочешь снежный ком.", "тонкие керри без защиты", 5),
        FunTheme("as_mage", "🌀", "Маг в скорость атаки", listOf("ranged", "poke"), "magic",
            listOf("attackSpeed", "magicPower", "lifesteal", "percentHP"), "movement", "Flicker / Purify",
            "Маг, который жжёт автоатаками (Перо небес + вампиризм). Кайтишь и не умираешь.",
            "Против мили-компов, которых можно держать на дистанции.", "мили-дайв без дальнего боя", 4),
        FunTheme("tank_mm", "🛡", "Стрелок-танк", listOf("ranged", "projectile"), null,
            listOf("hp", "armor", "magicDef", "percentHP", "attackSpeed"), "movement", "Aegis / Flicker",
            "Стрелок, которого нельзя сфокусить: живучий ДПС с % уроном по танкам.",
            "Против дайв-компов, когда команде нужен живучий керри.", "ассасины и дайв", 3),
        FunTheme("ap_support", "✨", "Саппорт в бурст", listOf("heal", "shield"), "magic",
            listOf("magicPower", "magicPen", "cdr", "burst"), "movement", "Flicker / Flameshot",
            "Хилер, который закерриает: полный AP и пробой. Лечение бонусом, урон — основной.",
            "Когда команде не хватает урона, а ты готов быть керри.", "тонкие команды без маг. защиты", 5),
    )

    fun funBuilds(heroId: String): List<FunBuild> {
        val hero = repo.byId(heroId) ?: return emptyList()
        val kit = repo.effectiveKit(hero)
        val itemList = repo.items.values.toList()
        fun fitsFun(it: Item, dmg: String): Boolean {
            val e = it.effects; val t = it.type.lowercase()
            if (dmg == "phys" && (t.contains("magic") || e.contains("magicPower") || e.contains("magicPen"))) return false
            if (dmg == "magic" && (e.contains("physAtk") || e.contains("crit") || e.contains("physPen"))) return false
            return true
        }
        fun isBootsKind(it: Item, kind: String): Boolean {
            val t = it.type.lowercase(); val n = it.name.lowercase()
            if (kind == "roam") return t.contains("roam") || Regex("favor|dire hit|conceal|encourage| roam", RegexOption.IGNORE_CASE).containsMatchIn(n)
            return t.contains("movement") || Regex("boots|ботинк", RegexOption.IGNORE_CASE).containsMatchIn(n)
        }
        val out = ArrayList<FunBuild>()
        for (theme in funThemes) {
            if (theme.requires.none { it in kit.traits }) continue
            if (theme.dmg != null && theme.dmg != kit.dmg && kit.dmg != "mixed") continue
            val dmg = theme.dmg ?: kit.dmg
            fun score(it: Item): Int {
                var v = 0
                for (e in it.effects) { val fi = theme.focus.indexOf(e); if (fi >= 0) v += if (fi < 2) 5 else 3 }
                if (!fitsFun(it, dmg)) v -= 20
                return v
            }
            val boots = itemList.filter { isBootsKind(it, theme.boots) }.maxByOrNull { score(it) }
            val rest = itemList.filter { !isBootsKind(it, "movement") && !isBootsKind(it, "roam") && fitsFun(it, dmg) }.sortedByDescending { score(it) }
            val build = ArrayList<Item>()
            if (boots != null) build.add(boots)
            for (it in rest) { if (build.size >= 6) break; if (!build.contains(it)) build.add(it) }
            out.add(FunBuild(theme.id, theme.emoji, theme.title, theme.desc, hero,
                build.map { FunItem(it, theme.focus.filter { f -> f in it.effects }.joinToString(", ").ifEmpty { "под тему" }) },
                theme.spell, theme.viability, theme.against, theme.funRating))
        }
        return out.sortedByDescending { it.funRating }
    }
}
