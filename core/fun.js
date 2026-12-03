// core/fun.js — ФАН-сборки: необычные, но рабочие билды под конкретные комбинации.
// Не тролль: каждая тема требует подходящих механик героя и даёт условия, когда она зайдёт.
import { effectiveKit } from './engine.js';

const THEMES = [
  {
    id: 'drain_roam', emoji: '🧛', ru: 'Дренаж-роум («роум на лечение»)',
    requires: ['sustain', 'regen', 'lifesteal', 'spellvamp', 'melee'],
    focus: ['lifesteal', 'spellVamp', 'hp', 'armor', 'magicDef', 'revive'],
    boots: 'roam', spell: 'Aegis / Revitalize',
    desc: 'Ты не лечишь союзников, но тебя невозможно убить: тянешь урон и живёшь за счёт вампиризма и регена.',
    viability: 'Когда команде нужен неубиваемый фронтлайн и сустейн, а хилера нет.',
    against: 'поук-компы и затяжные файты', fun: 4,
  },
  {
    id: 'damage_tank', emoji: '💥', ru: 'Танк в урон',
    requires: ['tanky'],
    focus: ['physAtk', 'magicPower', 'physPen', 'magicPen', 'crit', 'burst'],
    boots: 'movement', spell: 'Execute / Flicker',
    desc: 'Танк, который внезапно ваншотит. Контроль есть, а урон — сюрприз для врага.',
    viability: 'Когда в команде уже есть фронтлайн и контроль, и ты хочешь снежный ком.',
    against: 'тонкие керри без защиты', fun: 5,
  },
  {
    id: 'as_mage', emoji: '🌀', ru: 'Маг в скорость атаки',
    requires: ['ranged', 'poke'],
    dmg: 'magic',
    focus: ['attackSpeed', 'magicPower', 'lifesteal', 'percentHP'],
    boots: 'movement', spell: 'Flicker / Purify',
    desc: 'Маг, который жжёт автоатаками (Перо небес + вампиризм). Кайтишь и не умираешь.',
    viability: 'Против мили-компов, которых можно держать на дистанции.',
    against: 'мили-дайв без дальнего боя', fun: 4,
  },
  {
    id: 'tank_mm', emoji: '🛡', ru: 'Стрелок-танк',
    requires: ['ranged', 'projectile'],
    focus: ['hp', 'armor', 'magicDef', 'percentHP', 'attackSpeed'],
    boots: 'movement', spell: 'Aegis / Flicker',
    desc: 'Стрелок, которого нельзя сфокусить: живучий ДПС с % уроном по танкам.',
    viability: 'Против дайв-компов, когда команде нужен живучий керри.',
    against: 'ассасины и дайв', fun: 3,
  },
  {
    id: 'ap_support', emoji: '✨', ru: 'Саппорт в бурст',
    requires: ['heal', 'shield'],
    dmg: 'magic',
    focus: ['magicPower', 'magicPen', 'cdr', 'burst'],
    boots: 'movement', spell: 'Flicker / Flameshot',
    desc: 'Хилер, который закерриает: полный AP и пробой. Лечение бонусом, урон — основной.',
    viability: 'Когда команде не хватает урона, а ты готов быть керри.',
    against: 'тонкие команды без маг. защиты', fun: 5,
  },
];

function fits(item, dmg) {
  const e = item.effects || []; const t = (item.type || '').toLowerCase();
  if (dmg === 'phys' && (t.includes('magic') || e.includes('magicPower') || e.includes('magicPen'))) return false;
  if (dmg === 'magic' && (e.includes('physAtk') || e.includes('crit') || e.includes('physPen'))) return false;
  return true;
}
const isBootsType = (item, kind) => {
  const t = (item.type || '').toLowerCase(); const n = (item.name || '').toLowerCase();
  if (kind === 'roam') return t.includes('roam') || /favor|dire hit|conceal|encourage| roam/i.test(n);
  return t.includes('movement') || /boots|ботинк/i.test(n);
};

export function funBuilds(hero, { traits, rules, idx, items }) {
  const kit = effectiveKit(hero, idx);
  const itemList = Object.values(items || {});
  const out = [];
  for (const theme of THEMES) {
    if (theme.requires && !theme.requires.some((t) => kit.traits.includes(t))) continue;
    if (theme.dmg && theme.dmg !== kit.dmg && kit.dmg !== 'mixed') continue;
    const dmg = theme.dmg || kit.dmg;
    const score = (it) => {
      let v = 0;
      for (const e of it.effects || []) { const fi = theme.focus.indexOf(e); if (fi >= 0) v += fi < 2 ? 5 : 3; }
      if (!fits(it, dmg)) v -= 20;
      return v;
    };
    const boots = itemList.filter((it) => isBootsType(it, theme.boots)).sort((a, b) => score(b) - score(a))[0];
    const rest = itemList.filter((it) => !isBootsType(it, 'movement') && !isBootsType(it, 'roam') && fits(it, dmg)).sort((a, b) => score(b) - score(a));
    const build = [];
    if (boots) build.push(boots);
    for (const it of rest) { if (build.length >= 6) break; if (!build.includes(it)) build.push(it); }
    out.push({
      theme, hero, kit,
      items: build.map((it) => ({ item: it, reason: theme.focus.filter((f) => (it.effects || []).includes(f)).join(', ') || 'под тему' })),
      spell: theme.spell, viability: theme.viability, against: theme.against, fun: theme.fun,
    });
  }
  return out.sort((a, b) => b.fun - a.fun);
}
