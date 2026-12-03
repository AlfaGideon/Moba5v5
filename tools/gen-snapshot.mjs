// Генератор офлайн-снимка (fallback). Запускается: node tools/gen-snapshot.mjs
// Каталог берётся из трейтов; статы — нейтральные + несколько реальных значений
// (для демонстрации). Предметы — минимальный набор с тегами эффектов (только fallback,
// в live-режиме эффекты парсятся из настоящего каталога Moonton).
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';

const traits = JSON.parse(readFileSync('core/traits.json', 'utf8'));
const catalog = Object.entries(traits.heroes).map(([slug, t]) => ({
  id: slug, name: t.name, ru: t.ru, roles: t.roles, lanes: t.lanes, head: '',
}));

// Несколько реальных значений из официального API (патч начала декабря 2026),
// остальные — нейтральные 0.5, чтобы движок работал офлайн.
const real = {
  argus: { win: 0.5798, pick: 0.0057, ban: 0.0137 },
  sun: { win: 0.5545, pick: 0.0199, ban: 0.4696 },
  lolita: { win: 0.5564, pick: 0.0007, ban: 0.0024 },
  masha: { win: 0.5726, pick: 0.0023, ban: 0.1002 },
  khufra: { win: 0.5517, pick: 0.0042, ban: 0.031 },
  diggie: { win: 0.5492, pick: 0.0021, ban: 0.0431 },
  estes: { win: 0.5269, pick: 0.0059, ban: 0.4813 },
  bruno: { win: 0.5452, pick: 0.0076, ban: 0.0057 },
};
const stats = {};
for (const c of catalog) stats[c.id] = real[c.id] || { win: 0.5, pick: 0.007, ban: 0.02 };

// Минимальный fallback-набор предметов (теги эффектов, без чисел).
const I = (id, name, ru, type, effects) => ({ id, name, ru, type, icon: '', effects });
const items = {};
for (const it of [
  I('tough_boots', 'Tough Boots', 'Стойкие ботинки', 'movement', ['moveSpeed', 'tenacity', 'magicDef']),
  I('warrior_boots', 'Warrior Boots', 'Ботинки воина', 'movement', ['moveSpeed', 'armor']),
  I('swift_boots', 'Swift Boots', 'Быстрые ботинки', 'movement', ['moveSpeed', 'attackSpeed']),
  I('arcane_boots', 'Arcane Boots', 'Чародейские ботинки', 'movement', ['moveSpeed', 'magicPen']),
  I('magic_shoes', 'Magic Shoes', 'Магические ботинки', 'movement', ['moveSpeed', 'cdr']),
  I('demon_shoes', 'Demon Shoes', 'Ботинки демона', 'movement', ['moveSpeed', 'mana']),
  I('sea_halberd', 'Sea Halberd', 'Морская алебарда', 'attack', ['physAtk', 'attackSpeed', 'antiheal']),
  I('dominance_ice', 'Dominance Ice', 'Ледяное доминирование', 'defense', ['armor', 'mana', 'antiheal', 'cdr']),
  I('glowing_wand', 'Glowing Wand', 'Пылающий жезл', 'magic', ['magicPower', 'hp', 'antiheal', 'percentHP']),
  I('blade_of_despair', 'Blade of Despair', 'Клинок отчаяния', 'attack', ['physAtk']),
  I('berserkers_fury', "Berserker's Fury", 'Ярость берсерка', 'attack', ['physAtk', 'crit']),
  I('haas_claws', "Haas's Claws", 'Когти Хааса', 'attack', ['physAtk', 'lifesteal', 'attackSpeed']),
  I('windtalker', 'Windtalker', 'Говорящий с ветром', 'attack', ['attackSpeed', 'crit', 'moveSpeed']),
  I('wind_of_nature', 'Wind of Nature', 'Ветер природы', 'attack', ['physAtk', 'attackSpeed', 'physImmunity']),
  I('rose_gold', 'Rose Gold Meteor', 'Розово-золотой метеор', 'attack', ['physAtk', 'magicShield', 'lifesteal']),
  I('malefic_roar', 'Malefic Roar', 'Злобный рёв', 'attack', ['physAtk', 'physPen']),
  I('corrosion', 'Corrosion Scythe', 'Коса коррозии', 'attack', ['physAtk', 'attackSpeed', 'slow']),
  I('dhs', 'Demon Hunter Sword', 'Меч охотника на демонов', 'attack', ['physAtk', 'attackSpeed', 'percentHP']),
  I('golden_staff', 'Golden Staff', 'Золотой посох', 'attack', ['physAtk', 'attackSpeed']),
  I('heptaseas', 'Blade of the Heptaseas', 'Клинок семи морей', 'attack', ['physAtk', 'hp']),
  I('endless_battle', 'Endless Battle', 'Бесконечная битва', 'attack', ['physAtk', 'lifesteal', 'cdr', 'trueDamage', 'mana']),
  I('hunter_strike', 'Hunter Strike', 'Удар охотника', 'attack', ['physAtk', 'cdr', 'physPen']),
  I('war_axe', 'War Axe', 'Боевой топор', 'attack', ['physAtk', 'hp', 'spellVamp', 'trueDamage']),
  I('thunder_belt', 'Thunder Belt', 'Грозовой пояс', 'defense', ['hp', 'armor', 'cdr', 'trueDamage', 'slow']),
  I('antique_cuirass', 'Antique Cuirass', 'Старинная кираса', 'defense', ['hp', 'armor', 'physAtk']),
  I('blade_armor', 'Blade Armor', 'Шипованная броня', 'defense', ['armor', 'crit']),
  I('athena_shield', "Athena's Shield", 'Щит Афины', 'defense', ['hp', 'magicDef', 'magicShield']),
  I('radiant_armor', 'Radiant Armor', 'Сияющая броня', 'defense', ['hp', 'magicDef', 'magicShield']),
  I('oracle', 'Oracle', 'Оракул', 'defense', ['hp', 'magicDef', 'cdr']),
  I('immortality', 'Immortality', 'Бессмертие', 'defense', ['hp', 'revive', 'armor']),
  I('guardian_helmet', 'Guardian Helmet', 'Шлем стража', 'defense', ['hp', 'regen']),
  I('twilight_armor', 'Twilight Armor', 'Сумеречная броня', 'defense', ['hp', 'armor']),
  I('brute_force', 'Brute Force Breastplate', 'Нагрудник грубой силы', 'defense', ['hp', 'armor', 'moveSpeed']),
  I('queens_wings', "Queen's Wings", 'Крылья королевы', 'attack', ['physAtk', 'hp', 'spellVamp', 'cdr']),
  I('holy_crystal', 'Holy Crystal', 'Священный кристалл', 'magic', ['magicPower']),
  I('divine_glaive', 'Divine Glaive', 'Божественная глефа', 'magic', ['magicPower', 'magicPen']),
  I('genius_wand', 'Genius Wand', 'Жезл гения', 'magic', ['magicPower', 'magicPen', 'moveSpeed']),
  I('lightning_truncheon', 'Lightning Truncheon', 'Грозовой жезл', 'magic', ['magicPower', 'cdr', 'mana']),
  I('clock_of_destiny', 'Clock of Destiny', 'Часы судьбы', 'magic', ['magicPower', 'hp', 'mana']),
  I('concentrated_energy', 'Concentrated Energy', 'Концентрированная энергия', 'magic', ['magicPower', 'spellVamp', 'hp']),
  I('blood_wings', 'Blood Wings', 'Кровавые крылья', 'magic', ['magicPower', 'hp']),
  I('ice_queen_wand', 'Ice Queen Wand', 'Жезл ледяной королевы', 'magic', ['magicPower', 'spellVamp', 'slow', 'hp']),
  I('fleeting_time', 'Fleeting Time', 'Мимолётное время', 'magic', ['magicPower', 'cdr', 'mana']),
  I('winter_crown', 'Winter Crown', 'Зимняя корона', 'magic', ['magicPower', 'hp', 'stasis']),
  I('feather_heaven', 'Feather of Heaven', 'Перо небес', 'magic', ['magicPower', 'attackSpeed', 'lifesteal']),
  I('enchanted_talisman', 'Enchanted Talisman', 'Зачарованный талисман', 'magic', ['magicPower', 'cdr', 'mana']),
  I('cursed_helmet', 'Cursed Helmet', 'Проклятый шлем', 'defense', ['hp', 'magicDef', 'percentHP']),
]) items[it.id] = it;

const snapshot = {
  _comment: 'ОФЛАЙН-СНИМОК (fallback). В live-режиме все данные приходят из API Moonton и этот файл не используется. Статы здесь нейтральные + несколько реальных значений для демонстрации.',
  fetchedAt: Date.now(),
  patch: 'офлайн-снимок',
  catalog, stats, items,
};
mkdirSync('data', { recursive: true });
writeFileSync('data/snapshot.json', JSON.stringify(snapshot));
console.log('snapshot:', catalog.length, 'heroes,', Object.keys(items).length, 'items');
