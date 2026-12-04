package com.moba5v5.coach.data

// Модели данных. id — String (числовой id из live API или slug из офлайн-снимка).
import org.json.JSONObject

data class Hero(val id: String, val name: String, val ru: String, val roles: List<String>, val lanes: List<String>, val head: String = "")
data class Stat(val win: Double, val pick: Double, val ban: Double)
data class Item(val id: String, val name: String, val ru: String, val type: String, val icon: String, val effects: List<String>)
data class HeroTrait(val name: String, val ru: String, val dmg: String, val scaling: List<String>, val traits: List<String>)
data class Kit(val dmg: String, val traits: List<String>, val scaling: List<String>, val known: Boolean, val label: String)
data class CounterLaw(val a: String, val b: String, val w: Double, val why: String)
data class EffectMap(val need: String?, val scaling: String?, val why: String?)
data class Rules(val counterLaws: List<CounterLaw>, val synergyLaws: List<CounterLaw>, val itemEffectNeeds: Map<String, EffectMap>)
data class LiveBuild(val equipid: List<String>, val win: Double, val pick: Double, val emblem: String?, val spell: String?, val emblemId: String = "", val talents: List<String> = emptyList(), val emblemIcon: String = "", val spellIcon: String = "")
data class CounterEntry(val id: String, val inc: Double)
data class Need(val intensity: Int, val why: String)
data class GameState(val minute: Int = 10, val goldDiff: Int = 0, val fedEnemy: String? = null)
data class PoolEntry(val id: String, val tc: Int, val wc: Int)
data class Suggestion(val hero: Hero, val score: Double, val reasons: List<String>, val owned: Boolean = true)
data class BuildEntry(val item: Item?, val reason: String)
data class ReferenceBuild(val items: List<BuildEntry>, val win: Double, val pick: Double, val spell: String?, val emblem: String?, val emblemIcon: String = "", val spellIcon: String = "")
data class BuildResult(val items: List<BuildEntry>, val bought: List<BuildEntry>, val spell: String?, val emblem: String?, val needs: Map<String, Need>, val source: String, val reference: ReferenceBuild?, val emblemIcon: String = "", val spellIcon: String = "")
data class ThreatProfile(val tags: Map<String, Int>, val dmg: Map<String, Int>, val healSources: List<String>, val heroes: List<Pair<Hero, Kit>>)
data class Emblem(val id: String, val name: String, val desc: String, val icon: String = "", val tier: Int = 0)
data class Talent(val id: String, val name: String, val icon: String, val tier: Int, val desc: String)
data class PrepResult(val hero: Hero, val lane: String, val source: String, val emblem: String?, val spell: String?, val win: Double, val talents: List<Talent>, val items: List<Item>, val emblemIcon: String = "", val spellIcon: String = "")
data class FunItem(val item: Item, val reason: String)

val LANES_ALL = listOf("exp", "gold", "mid", "jungle", "roam")

// Фан-комбинации: из параметров героя (тип урона, скейл). Не привязаны к линии.
val FUN_RU = mapOf(
    "physAtk" to "Физ. урон", "magicPower" to "Маг. урон", "attackSpeed" to "Скорость атаки", "crit" to "Крит",
    "lifesteal" to "Физ. вамп", "spellVamp" to "Маг. вамп", "hp" to "Здоровье", "armor" to "Броня",
    "magicDef" to "Маг. защита", "cdr" to "Сокращение КД", "mana" to "Мана", "percentHP" to "Урон от % HP",
    "trueDamage" to "Чистый урон", "moveSpeed" to "Скорость движения", "physPen" to "Физ. пробой", "magicPen" to "Маг. пробой",
)
data class FunCombo(val title: String, val desc: String, val items: List<FunItem>, val overlap: Int, val checked: Boolean, val fit: Int)
data class AccountDashboard(val sid: Int?, val sids: List<Int>, val info: JSONObject?, val stats: JSONObject?, val frequent: JSONObject?, val matches: JSONObject?, val friends: JSONObject?, val privacy: JSONObject?)
