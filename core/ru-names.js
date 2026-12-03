// Русские названия для данных, которые API отдаёт только на английском
// (lang=ru на эти поля не влияет — проверено). Перевод собран вручную: где точного
// официального названия нет, стоит понятный перевод. Незнакомое название остаётся как есть.

export const RU_EMBLEMS = {
  'Basic Common': 'Базовая эмблема', 'Common': 'Базовая эмблема',
  'Custom Tank': 'Эмблема танка', 'Tank': 'Эмблема танка',
  'Custom Assassin': 'Эмблема убийцы', 'Assassin': 'Эмблема убийцы',
  'Custom Mage': 'Эмблема мага', 'Mage': 'Эмблема мага',
  'Custom Fighter': 'Эмблема бойца', 'Fighter': 'Эмблема бойца',
  'Custom Support': 'Эмблема поддержки', 'Support': 'Эмблема поддержки',
  'Custom Marksman': 'Эмблема стрелка', 'Marksman': 'Эмблема стрелка',
};

export const RU_TALENTS = {
  // Стандартные (тир 1–2)
  'Thrill': 'Азарт', 'Swift': 'Стремительность', 'Wilderness Blessing': 'Благословение дикой природы',
  'Seasoned Hunter': 'Опытный охотник', 'Vitality': 'Жизненная сила', 'Rupture': 'Разрыв',
  'Inspire': 'Вдохновение', 'Firmness': 'Стойкость', 'Festival of Blood': 'Пир крови',
  'Brave Smite': 'Храбрый удар', 'Agility': 'Ловкость', 'Pull Yourself Together': 'Собранность',
  'Focusing Mark': 'Метка фокуса', 'Fatal': 'Смертельный удар', 'Weapon Master': 'Мастер оружия',
  'Tenacity': 'Упорство', 'Master Assassin': 'Мастер-убийца', 'Bargain Hunter': 'Охотник за скидками',
  // Ключевые (тир 3)
  'Impure Rage': 'Нечистая ярость', 'Quantum Change': 'Квантовое превращение', 'Quantum Charge': 'Квантовое превращение',
  'War Cry': 'Боевой клич', 'Temporal Reign': 'Власть времени', 'Concussive Blast': 'Сотрясающий взрыв',
  'Killing Spree': 'Серия убийств', 'Lethal Ignition': 'Смертельное воспламенение',
  'Weakness Finder': 'Поиск слабостей',
};

export const RU_SPELLS = {
  'Flicker': 'Вспышка', 'Purify': 'Очищение', 'Aegis': 'Эгида', 'Revitalize': 'Оживление',
  'Execute': 'Казнь', 'Retribution': 'Каратель', 'Sprint': 'Спринт', 'Petrify': 'Окаменение',
  'Vengeance': 'Месть', 'Arrival': 'Прибытие', 'Inspire Spell': 'Вдохновение', 'Sanctuary': 'Святилище',
  'Flameshot': 'Огненный выстрел', 'Fire Shot': 'Огненный выстрел', 'Freeze': 'Заморозка',
  'Braveheart': 'Храбрость', 'Smite': 'Кара',
};

// Предметы из снапшота (имена, которые отдаёт живой API, совпадают с этими ключами).
export const RU_ITEMS = {
  'Tough Boots': 'Стойкие ботинки', 'Warrior Boots': 'Ботинки воина', 'Swift Boots': 'Быстрые ботинки',
  'Arcane Boots': 'Чародейские ботинки', 'Magic Shoes': 'Магические ботинки', 'Demon Shoes': 'Ботинки демона',
  'Sea Halberd': 'Морская алебарда', 'Dominance Ice': 'Ледяное доминирование', 'Glowing Wand': 'Пылающий жезл',
  'Blade of Despair': 'Клинок отчаяния', "Berserker's Fury": 'Ярость берсерка', "Haas's Claws": 'Когти Хааса',
  'Windtalker': 'Говорящий с ветром', 'Wind of Nature': 'Ветер природы', 'Rose Gold Meteor': 'Розово-золотой метеор',
  'Malefic Roar': 'Злобный рёв', 'Corrosion Scythe': 'Коса коррозии', 'Demon Hunter Sword': 'Меч охотника на демонов',
  'Golden Staff': 'Золотой посох', 'Blade of the Heptaseas': 'Клинок семи морей', 'Endless Battle': 'Бесконечная битва',
  'Hunter Strike': 'Удар охотника', 'War Axe': 'Боевой топор', 'Thunder Belt': 'Грозовой пояс',
  'Antique Cuirass': 'Старинная кираса', 'Blade Armor': 'Шипованная броня', "Athena's Shield": 'Щит Афины',
  'Radiant Armor': 'Сияющая броня', 'Oracle': 'Оракул', 'Immortality': 'Бессмертие',
  'Guardian Helmet': 'Шлем стража', 'Twilight Armor': 'Сумеречная броня',
  'Brute Force Breastplate': 'Нагрудник грубой силы', "Queen's Wings": 'Крылья королевы',
  'Holy Crystal': 'Священный кристалл', 'Divine Glaive': 'Божественная глефа', 'Genius Wand': 'Жезл гения',
  'Lightning Truncheon': 'Грозовой жезл', 'Clock of Destiny': 'Часы судьбы',
  'Concentrated Energy': 'Концентрированная энергия', 'Blood Wings': 'Кровавые крылья',
  'Ice Queen Wand': 'Жезл ледяной королевы', 'Fleeting Time': 'Мимолётное время', 'Winter Crown': 'Зимняя корона',
  'Feather of Heaven': 'Перо небес', 'Enchanted Talisman': 'Зачарованный талисман', 'Cursed Helmet': 'Проклятый шлем',
};

// Русское название по ключу; если нет — сам ключ (английский), без ошибок.
export function ruName(name, dict) {
  if (!name) return name;
  if (dict[name]) return dict[name];
  // «Demon Boots - Favor» → ищем базу «Demon Boots»
  const base = String(name).split(' - ')[0].trim();
  return dict[base] || name;
}
