// core/fun.js — ФАН-комбинации: нестандартные сборки, ВЫЧИСЛЯЕМЫЕ из параметров героя.
// Не привязаны к линии: герой может фармить где угодно, важны его цифры.
// Параметры: тип урона героя (физ/маг/смеш), его скейл (сила, магия, скорость атаки, HP...).
// Берём пару параметров «основа + второй», подбираем предметы под них. Предметы не того типа
// урона не берём (маг не получает физ. урон, Эйдора не собирается в физ. урон).
// Комбинации, похожие на популярные сборки из живой статистики, отбрасываем: остаются те,
// которые в статистике почти не встречаются.
import { effectiveKit } from './engine.js';

export const FAMILY = {
  physAtk: 'Физ. урон', magicPower: 'Маг. урон', attackSpeed: 'Скорость атаки', crit: 'Крит',
  lifesteal: 'Физ. вамп', spellVamp: 'Маг. вамп', hp: 'Здоровье', armor: 'Броня',
  magicDef: 'Маг. защита', cdr: 'Сокращение КД', mana: 'Мана', percentHP: 'Урон от % HP',
  trueDamage: 'Чистый урон', moveSpeed: 'Скорость движения', physPen: 'Физ. пробой', magicPen: 'Маг. пробой',
};
const FAMILY_LOWER = Object.fromEntries(Object.entries(FAMILY).map(([k, v]) => [k.toLowerCase(), v]));
const DMG_FAMILIES = {
  phys: ['physAtk', 'attackSpeed', 'crit', 'lifesteal', 'physPen', 'hp', 'armor', 'percentHP', 'trueDamage', 'moveSpeed', 'cdr'],
  magic: ['magicPower', 'magicPen', 'spellVamp', 'cdr', 'mana', 'hp', 'magicDef', 'percentHP', 'trueDamage', 'moveSpeed', 'attackSpeed'],
  mixed: Object.keys(FAMILY),
};
const OVERLAP_LIMIT = 4;   // из стольких и более предметов совпадение с живой сборкой — комбинация «уже играется»
const norm = (s) => String(s || '').toLowerCase();

function fits(item, dmg) {
  const e = item.effects || []; const t = (item.type || '').toLowerCase();
  if (dmg === 'phys' && (t.includes('magic') || e.includes('magicPower') || e.includes('magicPen'))) return false;
  if (dmg === 'magic' && (e.includes('physAtk') || e.includes('crit') || e.includes('physPen'))) return false;
  return true;
}
const isBoots = (item) => (item.type || '').toLowerCase().includes('movement') || /boots|ботинк/i.test(item.name || '');

export function funBuilds(hero, { idx, items, popular = [] }) {
  const kit = effectiveKit(hero, idx);
  const dmg = kit.dmg;
  const scaling = new Set((kit.scaling || []).map(norm));
  const allowed = DMG_FAMILIES[dmg] || DMG_FAMILIES.mixed;
  const all = Object.values(items || {});
  const boots = all.filter((it) => isBoots(it) && fits(it, dmg));
  const rest = all.filter((it) => !isBoots(it) && fits(it, dmg));
  const scalingRu = [...scaling].map((s) => FAMILY_LOWER[s] || s).join(', ') || 'не определён';
  const popularSets = popular.map((s) => new Set(s));

  const out = []; const seen = new Set();
  for (let i = 0; i < allowed.length; i++) for (let j = i + 1; j < allowed.length; j++) {
    const a = allowed[i]; const b = allowed[j];
    const score = (it) => {
      let v = 0;
      for (const e of it.effects || []) {
        if (e === a) v += 3; else if (e === b) v += 2;
        if (scaling.has(norm(e))) v += 1;
      }
      return v;
    };
    const ranked = rest.map((it) => [it, score(it)]).filter(([, v]) => v >= 2).sort((x, y) => y[1] - x[1]).map(([it]) => it);
    const bootPick = boots.map((it) => [it, score(it)]).sort((x, y) => y[1] - x[1])[0];
    const build = [];
    if (bootPick && bootPick[1] > 0) build.push(bootPick[0]);
    for (const it of ranked) { if (build.length >= 6) break; if (!build.includes(it)) build.push(it); }
    if (build.length < 4) continue;
    const overlap = popularSets.length ? Math.max(...popularSets.map((p) => build.filter((it) => p.has(String(it.id))).length)) : -1;
    if (overlap >= OVERLAP_LIMIT) continue;
    const sig = build.map((it) => it.id).sort().join(',');
    if (seen.has(sig)) continue; seen.add(sig);
    const fit = (scaling.has(norm(a)) ? 2 : 0) + (scaling.has(norm(b)) ? 1 : 0);
    const check = overlap < 0
      ? 'Сверки со статистикой нет.'
      : `Совпадает с популярными сборками в ${overlap} из ${build.length} предметов (порог отсева ${OVERLAP_LIMIT}).`;
    out.push({
      title: `${FAMILY[a]} + ${FAMILY[b]}`,
      desc: `Основа героя: ${scalingRu}. Строим на «${FAMILY[a]}» и «${FAMILY[b]}». ${check}`,
      a, b, fit, overlap, checked: overlap >= 0,
      items: build.map((it) => ({
        item: it,
        reason: `даёт: ${[a, b].filter((f) => (it.effects || []).includes(f)).map((f) => FAMILY[f]).join(', ') || 'ядро по скейлу героя'}`,
      })),
    });
  }
  return out.sort((x, y) => (y.fit - x.fit) || ((x.overlap < 0 ? 0 : x.overlap) - (y.overlap < 0 ? 0 : y.overlap))).slice(0, 4);
}
