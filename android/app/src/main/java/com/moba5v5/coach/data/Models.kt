package com.moba5v5.coach.data

// Модели данных. id — String (числовой id из live API или slug из офлайн-снимка).

data class Hero(val id: String, val name: String, val ru: String, val roles: List<String>, val lanes: List<String>, val head: String = "")
data class Stat(val win: Double, val pick: Double, val ban: Double)
data class Item(val id: String, val name: String, val ru: String, val type: String, val icon: String, val effects: List<String>)
data class HeroTrait(val name: String, val ru: String, val dmg: String, val scaling: List<String>, val traits: List<String>)
data class Kit(val dmg: String, val traits: List<String>, val scaling: List<String>, val known: Boolean, val label: String)
data class CounterLaw(val a: String, val b: String, val w: Double, val why: String)
data class EffectMap(val need: String?, val scaling: String?, val why: String?)
data class Rules(val counterLaws: List<CounterLaw>, val synergyLaws: List<CounterLaw>, val itemEffectNeeds: Map<String, EffectMap>)
data class LiveBuild(val equipid: List<String>, val win: Double, val pick: Double, val emblem: String?, val spell: String?)
data class CounterEntry(val id: String, val inc: Double)
data class Need(val intensity: Int, val why: String)
data class GameState(val minute: Int = 10, val goldDiff: Int = 0, val fedEnemy: String? = null)
data class PoolEntry(val id: String, val tc: Int, val wc: Int)
data class Suggestion(val hero: Hero, val score: Double, val reasons: List<String>)
data class BuildEntry(val item: Item?, val reason: String)
data class BuildResult(val items: List<BuildEntry>, val spell: String?, val emblem: String?, val needs: Map<String, Need>, val source: String)
data class ThreatProfile(val tags: Map<String, Int>, val dmg: Map<String, Int>, val healSources: List<String>, val heroes: List<Pair<Hero, Kit>>)
