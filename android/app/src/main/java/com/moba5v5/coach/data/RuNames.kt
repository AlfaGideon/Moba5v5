package com.moba5v5.coach.data

// Русские названия из API, который отдаёт только английский текст (lang=ru на них не влияет).
// Зеркало core/ru-names.js — держать в синхронизации. Незнакомое название остаётся как есть.
object RuNames {
    val EMBLEMS: Map<String, String> = mapOf(
        "Basic Common" to "Базовая эмблема",
        "Common" to "Базовая эмблема",
        "Custom Tank" to "Эмблема танка",
        "Tank" to "Эмблема танка",
        "Custom Assassin" to "Эмблема убийцы",
        "Assassin" to "Эмблема убийцы",
        "Custom Mage" to "Эмблема мага",
        "Mage" to "Эмблема мага",
        "Custom Fighter" to "Эмблема бойца",
        "Fighter" to "Эмблема бойца",
        "Custom Support" to "Эмблема поддержки",
        "Support" to "Эмблема поддержки",
        "Custom Marksman" to "Эмблема стрелка",
        "Marksman" to "Эмблема стрелка",
    )

    val TALENTS: Map<String, String> = mapOf(
        "Thrill" to "Азарт",
        "Swift" to "Стремительность",
        "Wilderness Blessing" to "Благословение дикой природы",
        "Seasoned Hunter" to "Опытный охотник",
        "Vitality" to "Жизненная сила",
        "Rupture" to "Разрыв",
        "Inspire" to "Вдохновение",
        "Firmness" to "Стойкость",
        "Festival of Blood" to "Пир крови",
        "Brave Smite" to "Храбрый удар",
        "Agility" to "Ловкость",
        "Pull Yourself Together" to "Собранность",
        "Focusing Mark" to "Метка фокуса",
        "Fatal" to "Смертельный удар",
        "Weapon Master" to "Мастер оружия",
        "Tenacity" to "Упорство",
        "Master Assassin" to "Мастер-убийца",
        "Bargain Hunter" to "Охотник за скидками",
        "Impure Rage" to "Нечистая ярость",
        "Quantum Change" to "Квантовое превращение",
        "Quantum Charge" to "Квантовое превращение",
        "War Cry" to "Боевой клич",
        "Temporal Reign" to "Власть времени",
        "Concussive Blast" to "Сотрясающий взрыв",
        "Killing Spree" to "Серия убийств",
        "Lethal Ignition" to "Смертельное воспламенение",
        "Weakness Finder" to "Поиск слабостей",
    )

    val SPELLS: Map<String, String> = mapOf(
        "Flicker" to "Вспышка",
        "Purify" to "Очищение",
        "Aegis" to "Эгида",
        "Revitalize" to "Оживление",
        "Execute" to "Казнь",
        "Retribution" to "Каратель",
        "Sprint" to "Спринт",
        "Petrify" to "Окаменение",
        "Vengeance" to "Месть",
        "Arrival" to "Прибытие",
        "Inspire Spell" to "Вдохновение",
        "Sanctuary" to "Святилище",
        "Flameshot" to "Огненный выстрел",
        "Fire Shot" to "Огненный выстрел",
        "Freeze" to "Заморозка",
        "Braveheart" to "Храбрость",
        "Smite" to "Кара",
    )

    val ITEMS: Map<String, String> = mapOf(
        "Tough Boots" to "Стойкие ботинки",
        "Warrior Boots" to "Ботинки воина",
        "Swift Boots" to "Быстрые ботинки",
        "Arcane Boots" to "Чародейские ботинки",
        "Magic Shoes" to "Магические ботинки",
        "Demon Shoes" to "Ботинки демона",
        "Sea Halberd" to "Морская алебарда",
        "Dominance Ice" to "Ледяное доминирование",
        "Glowing Wand" to "Пылающий жезл",
        "Blade of Despair" to "Клинок отчаяния",
        "Berserker's Fury" to "Ярость берсерка",
        "Haas's Claws" to "Когти Хааса",
        "Windtalker" to "Говорящий с ветром",
        "Wind of Nature" to "Ветер природы",
        "Rose Gold Meteor" to "Розово-золотой метеор",
        "Malefic Roar" to "Злобный рёв",
        "Corrosion Scythe" to "Коса коррозии",
        "Demon Hunter Sword" to "Меч охотника на демонов",
        "Golden Staff" to "Золотой посох",
        "Blade of the Heptaseas" to "Клинок семи морей",
        "Endless Battle" to "Бесконечная битва",
        "Hunter Strike" to "Удар охотника",
        "War Axe" to "Боевой топор",
        "Thunder Belt" to "Грозовой пояс",
        "Antique Cuirass" to "Старинная кираса",
        "Blade Armor" to "Шипованная броня",
        "Athena's Shield" to "Щит Афины",
        "Radiant Armor" to "Сияющая броня",
        "Oracle" to "Оракул",
        "Immortality" to "Бессмертие",
        "Guardian Helmet" to "Шлем стража",
        "Twilight Armor" to "Сумеречная броня",
        "Brute Force Breastplate" to "Нагрудник грубой силы",
        "Queen's Wings" to "Крылья королевы",
        "Holy Crystal" to "Священный кристалл",
        "Divine Glaive" to "Божественная глефа",
        "Genius Wand" to "Жезл гения",
        "Lightning Truncheon" to "Грозовой жезл",
        "Clock of Destiny" to "Часы судьбы",
        "Concentrated Energy" to "Концентрированная энергия",
        "Blood Wings" to "Кровавые крылья",
        "Ice Queen Wand" to "Жезл ледяной королевы",
        "Fleeting Time" to "Мимолётное время",
        "Winter Crown" to "Зимняя корона",
        "Feather of Heaven" to "Перо небес",
        "Enchanted Talisman" to "Зачарованный талисман",
        "Cursed Helmet" to "Проклятый шлем",
    )

    // Русское название по ключу; для «Name - Variant» ищем базу «Name»; нет перевода — оригинал.
    fun ru(name: String, dict: Map<String, String>): String {
        if (name.isEmpty()) return name
        dict[name]?.let { return it }
        val base = name.split(" - ")[0].trim()
        return dict[base] ?: name
    }

    fun ruOrNull(name: String?, dict: Map<String, String>): String? = name?.let { ru(it, dict) }

    // Точный перевод из словаря (или по базе «Name - Variant»); null — если в словаре нет.
    fun lookup(name: String, dict: Map<String, String>): String? {
        dict[name]?.let { return it }
        return dict[name.split(" - ")[0].trim()]
    }
}
