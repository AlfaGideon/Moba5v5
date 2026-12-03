// core/fun.js — ФАН-сборки: офф-роли, ВЫЧИСЛЯЕМЫЕ из параметров самого героя.
// Идея: у героя есть цифры (скейл/трейты), которые позволяют играть не на своей роли
// при другой сборке. Направление генерируется из кита, предметы скорятся по СКЕЙЛУ
// героя (основа) + twist офф-роли + ситуативным потребностям под врагов. Ничего не зашито.
import { effectiveKit, threatProfile, computeNeeds } from './engine.js';

// Направления-генераторы: gate по трейтам кита, twist — небольшая добавка к скейлу.
const DIRECTIONS = [
  { id: 'drain_roam', emoji: '🧛', ru: 'Дренаж-роум («роум на лечение»)',
    gate: ['sustain', 'regen', 'lifesteal', 'spellvamp', 'melee'],
    twist: ['lifesteal', 'spellVamp', 'hp', 'armor', 'magicDef', 'revive'],
    boots: 'roam', spell: 'Aegis / Revitalize',
    why: 'сустейн/вамп в ките', idea: 'неубиваемый фронтлайн за счёт вампиризма и регена', fun: 4 },
  { id: 'damage_tank', emoji: '💥', ru: 'Танк в урон',
    gate: ['tanky'],
    twist: ['physAtk', 'magicPower', 'physPen', 'magicPen', 'crit', 'percentHP'],
    boots: 'movement', spell: 'Execute / Flicker',
    why: 'танковость + контроль', idea: 'танк, который внезапно ваншотит', fun: 5 },
  { id: 'as_mage', emoji: '🌀', ru: 'Маг в скорость атаки',
    gate: ['ranged', 'poke'], dmg: 'magic',
    twist: ['attackSpeed', 'magicPower', 'lifesteal', 'percentHP'],
    boots: 'movement', spell: 'Flicker / Purify',
    why: 'дальний бой + пок', idea: 'маг, жгущий автоатаками', fun: 4 },
  { id: 'tank_mm', emoji: '🛡', ru: 'Стрелок-танк',
    gate: ['ranged', 'projectile'],
    twist: ['hp', 'armor', 'magicDef', 'percentHP', 'attackSpeed'],
    boots: 'movement', spell: 'Aegis / Flicker',
    why: 'дальний бой + projectile', idea: 'живучий ДПС стрелок', fun: 3 },
  { id: 'ap_support', emoji: '✨', ru: 'Саппорт в бурст',
    gate: ['heal', 'shield'], dmg: 'magic',
    twist: ['magicPower', 'magicPen', 'cdr', 'burst'],
    boots: 'movement', spell: 'Flicker / Flameshot',
    why: 'хил/щит + маг. урон', idea: 'хилер, который закерриает', fun: 5 },
];

const NEED_EFFECT = { antiHeal: 'antiheal', armor: 'armor', magicDef: 'magicDef', physPen: 'physPen', magicPen: 'magicPen', tankKill: 'percentHP', physImmunity: 'physImmunity', magicSurvive: 'magicShield', tenacity: 'tenacity', burstSurvive: 'stasis', lateSurvive: 'revive', kite: 'slow' };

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

function describeThreat(profile) {
  const parts = [];
  const heal = (profile.tags.heal || 0) + (profile.tags.regen || 0) + (profile.tags.lifesteal || 0) + (profile.tags.spellvamp || 0);
  if (heal >= 2) parts.push('много лечения → антихил');
  if ((profile.dmg.phys || 0) >= 3) parts.push('физ. урон → броня');
  if ((profile.dmg.magic || 0) >= 3) parts.push('маг. урон → маг. защита');
  if ((profile.tags.tanky || 0) >= 2) parts.push('танки → пробой/%HP');
  if ((profile.tags.burst || 0) >= 3) parts.push('бурст → выживание');
  return parts.join('; ');
}
function reasonFor(it, kit, d, needs, rules) {
  const why = [];
  for (const e of it.effects || []) {
    const m = rules.itemEffectNeeds[e];
    if (m?.scaling && kit.scaling.includes(m.scaling)) { why.push(`скейл ${m.scaling}`); break; }
  }
  const tw = d.twist.filter((f) => (it.effects || []).includes(f));
  if (tw.length) why.push(tw.slice(0, 2).join(', '));
  for (const [need, info] of Object.entries(needs)) {
    if ((it.effects || []).includes(NEED_EFFECT[need])) { why.push(info.why); break; }
  }
  return why.join(' · ') || 'под тему и скейл';
}
function viabilityText(kit, d, profile) {
  const base = `Кит позволяет: ${d.why}. `;
  const threat = describeThreat(profile);
  return base + (threat ? `Ситуативно: ${threat}.` : 'Бери, когда команде нужен этот профиль, а не стандартная роль.');
}

export function funBuilds(hero, { traits, rules, idx, items, enemies = [], gameState = {} }) {
  const kit = effectiveKit(hero, idx);
  const itemList = Object.values(items || {});
  const profile = threatProfile(enemies, idx);
  const needs = computeNeeds(profile, rules, gameState);
  const out = [];
  for (const d of DIRECTIONS) {
    if (!d.gate.some((t) => kit.traits.includes(t))) continue;
    if (d.dmg && d.dmg !== kit.dmg && kit.dmg !== 'mixed') continue;
    const dmg = d.dmg || kit.dmg;
    // Скоринг: СКЕЙЛ героя (основа) + twist офф-роли + ситуативные потребности.
    const score = (it) => {
      let v = 0;
      for (const e of it.effects || []) {
        const m = rules.itemEffectNeeds[e];
        if (m?.scaling && kit.scaling.includes(m.scaling)) v += 4;
        const ti = d.twist.indexOf(e); if (ti >= 0) v += ti < 2 ? 3 : 2;
        for (const [need, info] of Object.entries(needs)) if (NEED_EFFECT[need] === e) v += 2 * info.intensity;
      }
      if (!fits(it, dmg)) v -= 25;
      return v;
    };
    const boots = itemList.filter((it) => isBootsType(it, d.boots)).sort((a, b) => score(b) - score(a))[0];
    const rest = itemList.filter((it) => !isBootsType(it, 'movement') && !isBootsType(it, 'roam') && fits(it, dmg)).sort((a, b) => score(b) - score(a));
    const build = [];
    if (boots) build.push(boots);
    for (const it of rest) { if (build.length >= 6) break; if (!build.includes(it)) build.push(it); }
    out.push({
      theme: { id: d.id, emoji: d.emoji, ru: d.ru, desc: `${d.idea}. Основано на ките героя: ${d.why}.` },
      hero, kit,
      items: build.map((it) => ({ item: it, reason: reasonFor(it, kit, d, needs, rules) })),
      spell: d.spell, viability: viabilityText(kit, d, profile), against: describeThreat(profile) || 'под состав врага', fun: d.fun,
    });
  }
  return out.sort((a, b) => b.fun - a.fun);
}
