package com.moba5v5.coach.engine

import com.moba5v5.coach.data.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    private fun itemValue(item: Item?, kit: Kit, needs: Map<String, Need>, liveBonus: Map<String, Double>? = null): Double {
        if (item == null) return -999.0
        var v = 0.0
        for (e in item.effects) {
            val m = repo.rules.itemEffectNeeds[e] ?: continue
            if (m.need != null && needs[m.need] != null) v += 3 * needs[m.need]!!.intensity
            if (m.scaling != null && kit.scaling.contains(m.scaling)) v += 2
        }
        if (!fitsHero(item, kit)) v -= 10
        if (liveBonus != null) v += (liveBonus[item.id] ?: 0.0) * 1.5 // слабый живой сигнал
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
    private fun pickItemForNeed(need: String, kit: Kit, current: List<String>, liveBonus: Map<String, Double>? = null): Item? {
        val eff = needEffect(need)
        return repo.items.values.filter { it.effects.contains(eff) && fitsHero(it, kit) && !current.contains(it.id) }
            .maxByOrNull { itemValue(it, kit, mapOf(need to Need(3, "")), liveBonus) }
    }

    // Эмблема/заклинание ВЫЧИСЛЯЮТСЯ по роли/киту героя (не из чужой топ-сборки).
    private fun recommendEmblemSpell(hero: Hero, kit: Kit, needs: Map<String, Need>): Pair<String, String> {
        val role = hero.roles.firstOrNull() ?: "fighter"
        val emblem = when (role) {
            "tank" -> "Эмблема танка"; "support" -> "Эмблема поддержки"; "assassin" -> "Эмблема убийцы"
            "mage" -> "Эмблема мага"; "marksman" -> "Эмблема стрелка"; else -> "Эмблема бойца"
        }
        val spell = when {
            hero.lanes.contains("jungle") -> "Каратель (Retribution)"
            (needs["tenacity"]?.intensity ?: 0) >= 2 -> "Очищение (Purify)"
            (needs["burstSurvive"]?.intensity ?: 0) >= 2 -> "Эгида (Aegis)"
            role == "tank" || role == "support" -> if (kit.traits.contains("heal")) "Оживление (Revitalize)" else "Эгида (Aegis)"
            role == "mage" -> "Огненный выстрел (Flameshot)"
            role == "assassin" || role == "fighter" -> "Казнь (Execute)"
            else -> "Скачок (Flicker)"
        }
        return emblem to spell
    }

    // Сборка ВЫЧИСЛЯЕТСЯ из параметров героя + угроз. Купленное исключается.
    // Топ-сборка — только справка (reference), не копия. Порт core/engine.js solveBuild.
    fun solveBuild(myHero: Hero, enemies: List<Hero>, gs: GameState, liveBuilds: List<LiveBuild>, bought: List<String> = emptyList()): BuildResult {
        val kit = repo.effectiveKit(myHero)
        val profile = threatProfile(enemies)
        val needs = computeNeeds(profile, gs)
        val boughtSet = bought.map { it.toString() }.toHashSet()
        val reasons = HashMap<String, String>()

        // Справка: популярная сборка топов (для сравнения).
        val top = liveBuilds.maxByOrNull { it.pick }
        val reference = top?.let { t ->
            ReferenceBuild(t.equipid.filter { repo.items.containsKey(it) }.map { BuildEntry(repo.items[it], "") }, t.win, t.pick, t.spell, t.emblem, t.emblemIcon, t.spellIcon)
        }
        // Слабый живой сигнал: предмет из рабочих сборок (WR>50%).
        val liveBonus = HashMap<String, Double>()
        for (b in liveBuilds) {
            if (b.win <= 0.5) continue
            val w = (b.win - 0.5) * 2
            for (id in b.equipid) liveBonus[id] = (liveBonus[id] ?: 0.0) + w * (if (b.pick > 0) b.pick else 0.05)
        }

        // 1) Ядро из скейла героя (всегда основа). Купленное уже в сборке.
        val boughtItems = boughtSet.mapNotNull { repo.items[it] }
        val build = ArrayList<String>(boughtItems.map { it.id })
        boughtItems.forEach { reasons[it.id] = "куплено" }
        for (id in coreFromScaling(kit)) {
            if (build.size >= 6) break
            if (!build.contains(id)) { build.add(id); reasons[id] = if (isBoots(repo.items[id])) "ботинки под роль/угрозы" else "ядро из скейла героя: ${kit.scaling.joinToString(" / ")}" }
        }

        // 2) Адаптация под угрозы (купленное уже покрывает часть).
        val covered = HashSet<String>()
        build.filter { !isBoots(repo.items[it]) }.forEach { id ->
            val effs = repo.items[id]?.effects ?: emptyList()
            val survival = effs.contains("revive") || effs.contains("stasis")
            effs.forEach { e -> if (!(survival && (e == "armor" || e == "magicDef"))) covered.add(e) }
        }
        val flexStart = min(3, build.size)
        for ((need, info) in needs.entries.sortedByDescending { it.value.intensity }) {
            if (covered.contains(needEffect(need))) continue
            val cand = pickItemForNeed(need, kit, build, liveBonus) ?: continue
            if (build.size < 6) build.add(cand.id)
            else {
                var worstIdx = flexStart; var worstVal = Double.MAX_VALUE
                for (i in flexStart until build.size) {
                    if (boughtSet.contains(build[i])) continue
                    val v = itemValue(repo.items[build[i]], kit, needs, liveBonus); if (v < worstVal) { worstVal = v; worstIdx = i }
                }
                if (worstVal == Double.MAX_VALUE) continue
                build[worstIdx] = cand.id
            }
            covered.add(needEffect(need)); reasons[cand.id] = "${info.why} → ${repo.items[cand.id]?.ru ?: cand.id}"
        }
        // 3) Добор до 6 (исключая купленное и ботинки).
        while (build.size < 6) {
            val cand = repo.items.values.filter { fitsHero(it, kit) && !build.contains(it.id) && !isBoots(it) }.maxByOrNull { itemValue(it, kit, needs, liveBonus) } ?: break
            build.add(cand.id); reasons[cand.id] = "добор по скейлу героя"
        }
        fun rank(id: String): Int {
            val it = repo.items[id] ?: return 50; val e = it.effects
            if (isBoots(it)) return 0
            if (kit.traits.contains("earlygame") && (e.contains("physAtk") || e.contains("magicPower"))) return 1
            if (e.contains("armor") || e.contains("magicDef") || e.contains("hp")) return if (gs.goldDiff < 0) 2 else 4
            if (e.contains("revive") || e.contains("stasis")) return 5
            return 3
        }
        val all = build.distinct().take(6)
        val recommended = all.filter { !boughtSet.contains(it) }.sortedBy { rank(it) }
        val entries = recommended.map { BuildEntry(repo.items[it], reasons[it] ?: "") }
        val boughtEntries = boughtItems.map { BuildEntry(it, "куплено") }
        val rec = recommendEmblemSpell(myHero, kit, needs)
        return BuildResult(entries, boughtEntries, reference?.spell ?: rec.second, reference?.emblem ?: rec.first, needs, "computed", reference, reference?.emblemIcon ?: "", reference?.spellIcon ?: "")
    }

    // Таланты (слоты 1→3) по самой популярной живой сборке — для сборки и фана.
    suspend fun talentsFor(builds: List<LiveBuild>): List<Talent> {
        val top = builds.maxByOrNull { it.pick } ?: return emptyList()
        val emblems = repo.emblems()
        return top.talents.map { id ->
            val e = emblems[id]
            Talent(id, e?.name ?: "талант $id", e?.icon ?: "", e?.tier ?: 0, e?.desc ?: "")
        }.sortedBy { if (it.tier == 0) 9 else it.tier }
    }

    // ---- Подготовка ДО матча: эмблема, таланты, заклинание, ядро (порт core/index.js prep) ----
    suspend fun prep(heroId: String): PrepResult? {
        val hero = repo.byId(heroId) ?: return null
        val lane = hero.lanes.firstOrNull() ?: "gold"
        val builds = repo.builds(heroId, lane)
        val top = builds.maxByOrNull { it.pick }
        val emblems = repo.emblems()
        // Таланты — объекты с иконкой и слотом (tier), сортировка по слоту 1/2/3.
        val talents = (top?.talents ?: emptyList()).map { id ->
            val e = emblems[id]
            Talent(id, e?.name ?: "талант $id", e?.icon ?: "", e?.tier ?: 0, e?.desc ?: "")
        }.sortedBy { if (it.tier == 0) 9 else it.tier }
        // Ядро ВЫЧИСЛЯЕТСЯ из параметров героя; эмблема/заклинание — живой агрегат или по роли.
        val items = solveBuild(hero, emptyList(), GameState(), builds).items.mapNotNull { it.item }  // все 6 предметов сборки
        val rec = recommendEmblemSpell(hero, repo.effectiveKit(hero), emptyMap())
        return PrepResult(hero, lane, "computed", top?.emblem ?: rec.first, top?.spell ?: rec.second, top?.win ?: 0.0, talents, items, top?.emblemIcon ?: "", top?.spellIcon ?: "")
    }

    // ---- ФАН-комбинации: из ПАРАМЕТРОВ героя (тип урона, скейл), не из линии ----
    // Пара параметров «основа + второй» -> предметы под них. Предметы не того типа урона не берём.
    // Комбинации, похожие на популярные сборки из статистики (по всем линиям), отбрасываем.
    suspend fun funCombos(heroId: String): List<FunCombo> {
        val hero = repo.byId(heroId) ?: return emptyList()
        val kit = repo.effectiveKit(hero)
        val dmg = kit.dmg
        val scaling = kit.scaling.map { it.lowercase() }.toSet()
        val per = coroutineScope { LANES_ALL.map { lane -> async { repo.builds(heroId, lane) } }.awaitAll() }
        val popular: List<Set<String>> = per.flatten().map { it.equipid.toSet() }
        val all = repo.items.values.toList()
        val boots = all.filter { isBootsKind(it) && fitsDmg(it, dmg) }
        val rest = all.filter { !isBootsKind(it) && fitsDmg(it, dmg) }
        val allowed = when (dmg) {
            "phys" -> listOf("physAtk", "attackSpeed", "crit", "lifesteal", "physPen", "hp", "armor", "percentHP", "trueDamage", "moveSpeed", "cdr")
            "magic" -> listOf("magicPower", "magicPen", "spellVamp", "cdr", "mana", "hp", "magicDef", "percentHP", "trueDamage", "moveSpeed", "attackSpeed")
            else -> FUN_RU.keys.toList()
        }
        val scalingRu = scaling.map { s -> FUN_RU.entries.firstOrNull { it.key.lowercase() == s }?.value ?: s }.joinToString(", ").ifEmpty { "не определён" }
        val out = ArrayList<FunCombo>(); val seen = HashSet<String>()
        for (i in allowed.indices) for (j in i + 1 until allowed.size) {
            val a = allowed[i]; val b = allowed[j]
            fun score(it: Item): Int {
                var v = 0
                for (e in it.effects) {
                    if (e == a) v += 3 else if (e == b) v += 2
                    if (scaling.contains(e.lowercase())) v += 1
                }
                return v
            }
            val ranked = rest.map { it to score(it) }.filter { it.second >= 2 }.sortedByDescending { it.second }.map { it.first }
            val bootPick = boots.map { it to score(it) }.maxByOrNull { it.second }
            val build = ArrayList<Item>()
            if (bootPick != null && bootPick.second > 0) build.add(bootPick.first)
            for (it in ranked) { if (build.size >= 6) break; if (!build.contains(it)) build.add(it) }
            if (build.size < 4) continue
            val overlap = if (popular.isEmpty()) -1 else popular.maxOf { p -> build.count { p.contains(it.id) } }
            if (overlap >= 4) continue
            val sig = build.map { it.id }.sorted().joinToString(",")
            if (!seen.add(sig)) continue
            val fit = (if (scaling.contains(a.lowercase())) 2 else 0) + (if (scaling.contains(b.lowercase())) 1 else 0)
            val check = if (overlap < 0) "Сверки со статистикой нет." else "Совпадает с популярными сборками в $overlap из ${build.size} предметов (порог отсева 4)."
            out.add(FunCombo(
                title = "${FUN_RU[a]} + ${FUN_RU[b]}",
                desc = "Основа героя: $scalingRu. Строим на «${FUN_RU[a]}» и «${FUN_RU[b]}». $check",
                items = build.map { FunItem(it, "даёт: ${listOf(a, b).filter { f -> it.effects.contains(f) }.joinToString(", ") { f -> FUN_RU[f] ?: f }.ifEmpty { "ядро по скейлу героя" }}") },
                overlap = overlap, checked = overlap >= 0, fit = fit,
            ))
        }
        return out.sortedWith(compareByDescending<FunCombo> { it.fit }.thenBy { if (it.overlap < 0) 0 else it.overlap }).take(4)
    }

    private fun isBootsKind(it: Item): Boolean =
        it.type.lowercase().contains("movement") || Regex("boots|ботинк", RegexOption.IGNORE_CASE).containsMatchIn(it.name)

    private fun fitsDmg(item: Item, dmg: String): Boolean {
        val e = item.effects; val t = item.type.lowercase()
        if (dmg == "phys" && (t.contains("magic") || e.contains("magicPower") || e.contains("magicPen"))) return false
        if (dmg == "magic" && (e.contains("physAtk") || e.contains("crit") || e.contains("physPen"))) return false
        return true
    }
}
