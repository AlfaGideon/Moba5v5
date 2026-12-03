// core/engine.js — Слой 3: РЕШАТЕЛЬ. Чистые функции рассуждения.
// Ничего не захардкожено о силе героев или сборках: всё вычисляется из
// механик (traits+rules) и живых данных (stats/counters/builds/items),
// которые приходят снаружи. Поэтому результат меняется и от патча, и от матча к матчу.

export const norm = (s) => String(s || '').toLowerCase().replace(/[\s.'’\-&:]/g, '');

// Индекс трейтов по EN и RU имени — для сопоставления с живым каталогом.
export function buildTraitIndex(traits) {
  const idx = new Map();
  for (const [slug, t] of Object.entries(traits.heroes || {})) {
    const rec = { slug, ...t };
    if (t.name) idx.set(norm(t.name), rec);
    if (t.ru) idx.set(norm(t.ru), rec);
  }
  return idx;
}
export const traitsFor = (hero, idx) => idx.get(norm(hero?.name)) || idx.get(norm(hero?.ru)) || null;

// Средний профиль роли — fallback для новых героев без трейтов.
const ROLE_AVG = {
  tank:     { dmg: 'phys',  traits: ['tanky', 'cc', 'melee'], scaling: ['hp', 'cdr'] },
  support:  { dmg: 'magic', traits: ['heal', 'immobile', 'squishy'], scaling: ['magicPower', 'cdr', 'mana'] },
  fighter:  { dmg: 'phys',  traits: ['melee', 'sustain'], scaling: ['physAtk', 'hp'] },
  assassin: { dmg: 'phys',  traits: ['burst', 'dash', 'melee', 'squishy'], scaling: ['physAtk', 'cdr'] },
  mage:     { dmg: 'magic', traits: ['burst', 'squishy', 'ranged'], scaling: ['magicPower', 'cdr', 'mana'] },
  marksman: { dmg: 'phys',  traits: ['ranged', 'squishy', 'projectile', 'lategame'], scaling: ['physAtk', 'crit', 'attackSpeed'] },
};
export function effectiveKit(hero, idx) {
  const t = traitsFor(hero, idx);
  if (t) return { dmg: t.dmg, traits: t.traits, scaling: t.scaling, known: true, ru: t.ru, name: t.name };
  const role = (hero?.roles && hero.roles[0]) || 'fighter';
  const avg = ROLE_AVG[role] || ROLE_AVG.fighter;
  return { dmg: avg.dmg, traits: avg.traits, scaling: avg.scaling, known: false, ru: hero?.ru || hero?.name, name: hero?.name };
}

// Эмблема и боевое заклинание — ВЫЧИСЛЯЮТСЯ по роли/киту героя (его параметры),
// а не берутся из чужой топ-сборки. Живой агрегат используется только если он есть.
const EMBLEM_BY_ROLE = { tank: 'Эмблема танка', support: 'Эмблема поддержки', fighter: 'Эмблема бойца', assassin: 'Эмблема убийцы', mage: 'Эмблема мага', marksman: 'Эмблема стрелка' };
export function recommendEmblemSpell(hero, kit, needs = {}) {
  const role = (hero?.roles && hero.roles[0]) || 'fighter';
  const lanes = hero?.lanes || [];
  const emblem = EMBLEM_BY_ROLE[role] || 'Эмблема бойца';
  let spell;
  if (lanes.includes('jungle')) spell = 'Каратель (Retribution)';
  else if ((needs.tenacity?.intensity || 0) >= 2) spell = 'Очищение (Purify)';
  else if ((needs.burstSurvive?.intensity || 0) >= 2) spell = 'Эгида (Aegis)';
  else if (role === 'tank' || role === 'support') spell = kit.traits.includes('heal') ? 'Оживление (Revitalize)' : 'Эгида (Aegis)';
  else if (role === 'mage') spell = 'Огненный выстрел (Flameshot)';
  else if (role === 'assassin' || role === 'fighter') spell = 'Казнь (Execute)';
  else spell = 'Скачок (Flicker)';
  return { emblem, spell, source: 'computed' };
}

// ---- Профиль угроз вражеской команды ------------------------------------
export function threatProfile(enemies, idx) {
  const p = { tags: {}, dmg: { phys: 0, magic: 0, mixed: 0 }, healSources: [], heroes: [] };
  for (const e of enemies) {
    if (!e) continue;
    const kit = effectiveKit(e, idx);
    p.heroes.push({ hero: e, kit });
    for (const t of kit.traits) p.tags[t] = (p.tags[t] || 0) + 1;
    p.dmg[kit.dmg] = (p.dmg[kit.dmg] || 0) + 1;
    if (['heal', 'regen', 'lifesteal', 'spellvamp', 'sustain'].some((t) => kit.traits.includes(t))) {
      p.healSources.push(kit.ru || kit.name);
    }
  }
  return p;
}

// ---- Активные потребности (что должна закрыть сборка/пик) ---------------
export function computeNeeds(profile, rules, gameState = {}) {
  const needs = {};
  const th = rules.needThresholds;
  const tagCount = (tags) => tags.reduce((s, t) => s + (profile.tags[t] || 0), 0);
  const dmgCount = (d) => profile.dmg[d] || 0;

  const add = (key, intensity, why) => { needs[key] = { intensity: Math.min(3, intensity), why }; };

  // Антихил: много источников лечения ИЛИ один сильный хилер
  const healScore = tagCount(['heal', 'regen', 'lifesteal', 'spellvamp', 'sustain']);
  const strongHeal = profile.heroes.filter((h) => h.kit.traits.includes('heal')).length;
  if (healScore >= th.antiHeal.min || strongHeal >= 1) {
    add('antiHeal', strongHeal >= 1 ? 3 : Math.min(3, healScore), `лечение врага: ${profile.healSources.join(', ')}`);
  }
  if (dmgCount('phys') >= th.armor.min) add('armor', dmgCount('phys') - 1, `${dmgCount('phys')} источника физ. урона`);
  if (dmgCount('magic') >= th.magicDef.min) add('magicDef', dmgCount('magic') - 1, `${dmgCount('magic')} источника маг. урона`);
  if (tagCount(['tanky']) >= th.physPen.min) add('physPen', tagCount(['tanky']), `${tagCount(['tanky'])} танка/жирных цели`);
  if (tagCount(['tanky']) >= th.magicPen.min) add('magicPen', tagCount(['tanky']), `${tagCount(['tanky'])} жирных цели`);
  if (tagCount(['tanky', 'shield']) >= th.tankKill.min) add('tankKill', tagCount(['tanky', 'shield']), 'много брони/щитов');
  if (tagCount(['burst']) >= th.burstSurvive.min) add('burstSurvive', tagCount(['burst']) - 1, 'много бурста');
  if (tagCount(['cc', 'suppression']) >= th.tenacity.min) add('tenacity', tagCount(['cc', 'suppression']) - 1, 'много контроля');

  // Физ/маг иммунитет — если есть fed бурст-керри соответствующего типа
  const physBurst = profile.heroes.filter((h) => h.kit.traits.includes('burst') && h.kit.dmg === 'phys').length;
  const magicBurst = profile.heroes.filter((h) => h.kit.traits.includes('burst') && h.kit.dmg === 'magic').length;
  if (physBurst >= th.physImmunity.min) add('physImmunity', physBurst, 'физ. бурст-дайв');
  if (magicBurst >= th.magicSurvive.min) add('magicSurvive', magicBurst, 'маг. бурст');
  if ((gameState.minute || 0) >= th.lateSurvive.minute) add('lateSurvive', 2, 'лейт-гейм');

  // Фед-керри врага усиливает соответствующую защиту
  if (gameState.fedEnemy) {
    const fed = profile.heroes.find((h) => String(h.hero.id) === String(gameState.fedEnemy));
    if (fed) {
      if (fed.kit.dmg === 'phys') add('armor', 3, `${fed.kit.ru} раскормлен(а)`);
      if (fed.kit.dmg === 'magic') add('magicDef', 3, `${fed.kit.ru} раскормлен(а)`);
      if (fed.kit.traits.includes('burst')) add('burstSurvive', 3, `${fed.kit.ru} бурстит`);
    }
  }
  return needs;
}

// ---- Механический матчап (законы, не пары) ------------------------------
export function matchup(aKit, bKit, laws) {
  let score = 0; const reasons = [];
  for (const law of laws) {
    if (aKit.traits.includes(law.a) && bKit.traits.includes(law.b)) {
      score += law.w; reasons.push(`${law.why} (${law.a}→${law.b})`);
    }
  }
  return { score, reasons };
}

const z = (x, mean, sd) => (sd ? (x - mean) / sd : 0);

// ---- Контрпики: механики × живые контры × мета × синергия ---------------
export function counterSuggestions(ctx) {
  const { myLane, myLanes, enemies, allies, catalog, stats = {}, counters = {}, traits, rules, idx, pool = [], owned = null, ownedOnly = false, weights = {} } = ctx;
  const W = { mech: 1.0, live: 40, meta: 2.0, syn: 0.8, pool: 2.5, ...weights };
  const poolMap = new Map(pool.map((p) => [String(p.id), p]));
  // Мульти-роли: несколько линий или генералист (all / пусто = без фильтра).
  const lanes = (myLanes && myLanes.length) ? myLanes : (myLane ? [myLane] : []);
  const generalist = lanes.length === 0 || lanes.includes('all');
  const ownedSet = owned ? new Set(owned.map(String)) : null;
  const enemyKits = enemies.filter(Boolean).map((e) => ({ hero: e, kit: effectiveKit(e, idx) }));
  const allyKits = allies.filter(Boolean).map((a) => ({ hero: a, kit: effectiveKit(a, idx) }));

  // нормировка винрейта для мета-силы
  const wrs = Object.values(stats).map((s) => s.win).filter((x) => x > 0);
  const mean = wrs.reduce((a, b) => a + b, 0) / (wrs.length || 1);
  const sd = Math.sqrt(wrs.reduce((a, b) => a + (b - mean) ** 2, 0) / (wrs.length || 1)) || 0.03;

  const out = [];
  for (const c of catalog) {
    const cLanes = c.lanes || [];
    if (!generalist && cLanes.length && !cLanes.some((l) => lanes.includes(l))) continue;
    if (enemies.some((e) => e && String(e.id) === String(c.id))) continue;
    if (allies.some((a) => a && String(a.id) === String(c.id))) continue;
    const isOwned = ownedSet ? ownedSet.has(String(c.id)) : true;
    if (ownedSet && ownedOnly && !isOwned) continue;
    const kit = effectiveKit(c, idx);
    let mech = 0, live = 0, syn = 0; const reasons = [];

    for (const { hero: e, kit: ek } of enemyKits) {
      const fwd = matchup(kit, ek, rules.counterLaws);
      const back = matchup(ek, kit, rules.counterLaws);
      mech += fwd.score - back.score;
      if (fwd.score > back.score && fwd.reasons.length) reasons.push(`против ${ek.ru || ek.name}: ${fwd.reasons[0]}`);
      // живые контры Moonton: кто бьёт врага E (inc<0 у E)
      const beatenBy = (counters[e.id] || []).filter((x) => x.inc < 0);
      const hit = beatenBy.find((x) => String(x.id) === String(c.id));
      if (hit) { live += Math.abs(hit.inc); reasons.push(`по данным Moonton контрит ${ek.ru || ek.name} (+${(Math.abs(hit.inc) * 100).toFixed(1)}% WR)`); }
    }
    for (const { hero: al, kit: ak } of allyKits) {
      for (const law of rules.synergyLaws) {
        if ((kit.traits.includes(law.a) && ak.traits.includes(law.b)) || (kit.traits.includes(law.b) && ak.traits.includes(law.a))) {
          syn += law.w; if (syn <= 2) reasons.push(`синергия с ${ak.ru || ak.name}: ${law.why}`);
        }
      }
    }
    const s = stats[c.id] || {};
    const meta = z(s.win || mean, mean, sd);
    if ((s.win || 0) > 0.52) reasons.push(`винрейт ${((s.win) * 100).toFixed(1)}% в текущем патче`);
    if (!kit.known) reasons.push('новый герой — оценка по живым данным');

    // Персонализация: бонус героям из пула игрока (с учётом его личного WR).
    let poolBonus = 0;
    const mine = poolMap.get(String(c.id));
    if (mine) {
      const myWr = mine.tc ? mine.wc / mine.tc : 0.5;
      poolBonus = 1 + Math.max(0, myWr - 0.5) * 4 + Math.min(1, (mine.tc || 0) / 50);
      reasons.unshift(`из твоего пула: ${mine.tc || 0} матчей, WR ${(myWr * 100).toFixed(0)}%`);
    }

    let score = W.mech * mech + W.live * live + W.meta * meta + W.syn * syn + W.pool * poolBonus;
    if (ownedSet && !isOwned) { score -= 6; reasons.push('не куплен — нужно купить'); }
    out.push({ hero: c, kit, score, owned: isOwned, parts: { mech, live, meta, syn, pool: poolBonus }, reasons: reasons.slice(0, 4) });
  }
  return out.sort((a, b) => b.score - a.score);
}

// ---- Баны: мета-сила × давление на мою роль -----------------------------
export function banSuggestions(ctx) {
  const { myLane, myLanes, catalog, stats = {}, traits, rules, idx } = ctx;
  const lanes = (myLanes && myLanes.length) ? myLanes : (myLane ? [myLane] : []);
  const generalist = lanes.length === 0 || lanes.includes('all');
  const laneHeroes = generalist ? catalog : catalog.filter((c) => (c.lanes || []).some((l) => lanes.includes(l)));
  const laneKits = laneHeroes.map((c) => effectiveKit(c, idx));
  const wrs = Object.values(stats).map((s) => s.win).filter((x) => x > 0);
  const mean = wrs.reduce((a, b) => a + b, 0) / (wrs.length || 1);

  const out = [];
  for (const h of catalog) {
    const kit = effectiveKit(h, idx);
    const s = stats[h.id] || {};
    const metaStrength = Math.max(0, (s.win || mean) - 0.5) * 100 + (s.ban || 0) * 40;
    // давление на мою линию: насколько H контрит типичных героев моей линии
    let pressure = 0; const pressureReasons = [];
    for (const lk of laneKits) {
      const m = matchup(kit, lk, rules.counterLaws);
      pressure += m.score;
      if (m.score >= 3 && pressureReasons.length < 2) pressureReasons.push(`${m.reasons[0]} против ${lk.ru || lk.name}`);
    }
    pressure = laneKits.length ? pressure / laneKits.length : 0;
    const score = metaStrength * 0.6 + pressure * 2.0 + (s.ban || 0) * 30;
    const reasons = [];
    if ((s.ban || 0) > 0.15) reasons.push(`банят в ${((s.ban) * 100).toFixed(0)}% матчей`);
    if ((s.win || 0) > 0.52) reasons.push(`винрейт ${((s.win) * 100).toFixed(1)}%`);
    reasons.push(...pressureReasons);
    if (!reasons.length) reasons.push('сильный универсальный пик');
    out.push({ hero: h, kit, score, parts: { metaStrength, pressure }, reasons: reasons.slice(0, 3) });
  }
  return out.sort((a, b) => b.score - a.score);
}

// ---- Сборка: живое ядро + адаптация.flex-слотов под матч ----------------
export function solveBuild(ctx) {
  const { myHero, enemies, allies, gameState = {}, liveBuilds = [], items = {}, traits, rules, idx, bought = [] } = ctx;
  const kit = effectiveKit(myHero, idx);
  const profile = threatProfile(enemies, idx);
  const needs = computeNeeds(profile, rules, gameState);
  const itemList = Object.values(items);
  const has = (id) => items[id];
  const effectOf = (it) => it?.effects || [];
  const boughtSet = new Set(bought.map(String));

  // Справочно: популярная сборка топов — только для сравнения, НЕ рекомендация.
  // Топ-игрок может «задрачивать» одну сборку с низким WR, поэтому копию не делаем.
  let reference = null;
  if (liveBuilds.length) {
    const top = [...liveBuilds].sort((a, b) => (b.pick || 0) - (a.pick || 0))[0];
    reference = {
      items: (top.equipid || []).filter(has).map((id) => ({ item: has(id) })),
      win: top.win || null, pick: top.pick || null, spell: top.spell || null, emblem: top.emblem || null,
      spellIcon: top.spellIcon || null, emblemIcon: top.emblemIcon || null,
    };
  }
  // Слабый живой сигнал: предмет из рабочих сборок (WR>50%) получает небольшой бонус,
  // но не определяет сборку — основа всегда параметры героя.
  const liveBonus = new Map();
  for (const b of liveBuilds) {
    if ((b.win || 0) <= 0.5) continue;
    const w = (b.win - 0.5) * 2;
    for (const id of b.equipid || []) liveBonus.set(String(id), (liveBonus.get(String(id)) || 0) + w * (b.pick || 0.05));
  }

  const reasons = new Map();
  const mark = (id, why) => reasons.set(String(id), why);
  const isBoots = (id) => { const t = (has(id)?.type || '').toLowerCase(); return t.includes('movement') || t.includes('roam') || t.includes('jungle') || /boots|ботинк/i.test(has(id)?.name || ''); };

  // 1) Ядро ВЫЧИСЛЯЕТСЯ из скейла героя (всегда основа). Купленное уже в сборке.
  const boughtItems = [...boughtSet].map(has).filter(Boolean);
  let build = boughtItems.map((it) => String(it.id));
  boughtItems.forEach((it) => mark(it.id, 'куплено'));
  for (const id of coreFromScaling(kit, itemList, rules)) {
    if (build.length >= 6) break;
    if (!build.includes(String(id))) { build.push(String(id)); mark(id, isBoots(id) ? 'ботинки под роль/угрозы' : `ядро из скейла героя: ${kit.scaling.join(' / ')}`); }
  }

  // 2) Адаптация под угрозы: закрываем потребности (купленное уже покрывает часть).
  const covered = new Set();
  build.filter((id) => !isBoots(id)).forEach((id) => {
    const effs = effectOf(has(id));
    const survivalActive = effs.includes('revive') || effs.includes('stasis');
    effs.forEach((e) => { if (survivalActive && (e === 'armor' || e === 'magicDef')) return; covered.add(e); });
  });
  const flexStart = Math.min(3, build.length);
  const sortedNeeds = Object.entries(needs).sort((a, b) => b[1].intensity - a[1].intensity);
  for (const [need, info] of sortedNeeds) {
    if (covered.has(needEffect(need, rules))) continue;
    const cand = pickItemForNeed(need, kit, itemList, rules, build, liveBonus);
    if (!cand) continue;
    if (build.length < 6) build.push(String(cand.id));
    else {
      let worstIdx = flexStart, worstVal = Infinity;
      for (let i = flexStart; i < build.length; i++) {
        if (boughtSet.has(String(build[i]))) continue; // купленное не заменяем
        const v = itemValue(has(build[i]), kit, needs, rules, liveBonus);
        if (v < worstVal) { worstVal = v; worstIdx = i; }
      }
      if (worstVal === Infinity) continue;
      build[worstIdx] = String(cand.id);
    }
    covered.add(needEffect(need, rules));
    mark(cand.id, `${info.why} → ${cand.ru || cand.name}`);
  }

  // 3) Добор до 6 лучшим оставшимся (исключая купленное и ботинки).
  while (build.length < 6) {
    const cand = itemList.filter((it) => fitsHero(it, kit) && !build.includes(String(it.id)) && !isBoots(it.id))
      .sort((a, b) => itemValue(b, kit, needs, rules, liveBonus) - itemValue(a, kit, needs, rules, liveBonus))[0];
    if (!cand) break;
    build.push(String(cand.id)); mark(cand.id, 'добор по скейлу героя');
  }

  build = [...new Set(build)].slice(0, 6);
  // Рекомендации = только НЕкупленное, в порядке покупки. Купленное возвращаем отдельно.
  const recommended = build.filter((id) => !boughtSet.has(String(id)));
  const ordered = orderBuild(recommended, items, kit, gameState);

  // Эмблема/заклинание: живой агрегат если есть, иначе ВЫЧИСЛЯЕМ по роли героя.
  const rec = recommendEmblemSpell(myHero, kit, needs);
  return {
    items: ordered.map((id) => ({ item: has(id), reason: reasons.get(String(id)) || '' })),
    bought: boughtItems.map((it) => ({ item: it, reason: 'куплено' })),
    spell: reference?.spell || rec.spell,
    emblem: reference?.emblem || rec.emblem,
    spellIcon: reference?.spellIcon || null,
    emblemIcon: reference?.emblemIcon || null,
    emblemSpellSource: reference?.spell ? 'live' : 'computed',
    needs, profile, kit, reference,
    source: 'computed',
  };
}

function needEffect(need, rules) {
  // потребность → эффект предмета, который её закрывает
  const map = { antiHeal: 'antiheal', armor: 'armor', magicDef: 'magicDef', physPen: 'physPen', magicPen: 'magicPen', tankKill: 'percentHP', physImmunity: 'physImmunity', magicSurvive: 'magicShield', tenacity: 'tenacity', burstSurvive: 'stasis', lateSurvive: 'revive', kite: 'slow' };
  return map[need] || need;
}
function fitsHero(item, kit) {
  const e = item.effects || [];
  const t = (item.type || '').toLowerCase();
  if (kit.dmg === 'phys' && (t.includes('magic') || e.includes('magicPower') || e.includes('magicPen'))) return false;
  if (kit.dmg === 'magic' && (e.includes('physAtk') || e.includes('crit') || e.includes('physPen') || e.includes('lifesteal'))) return false;
  return true;
}
function itemValue(item, kit, needs, rules, liveBonus) {
  if (!item) return -999;
  let v = 0;
  for (const e of item.effects || []) {
    const map = rules.itemEffectNeeds[e];
    if (!map) continue;
    if (map.need && needs[map.need]) v += 3 * needs[map.need].intensity;
    if (map.scaling && kit.scaling.includes(map.scaling)) v += 2;
  }
  if (!fitsHero(item, kit)) v -= 10;
  if (liveBonus) v += (liveBonus.get(String(item.id)) || 0) * 1.5; // слабый живой сигнал
  return v;
}
function pickItemForNeed(need, kit, itemList, rules, current, liveBonus) {
  const eff = needEffect(need, rules);
  const cands = itemList.filter((it) => (it.effects || []).includes(eff) && fitsHero(it, kit) && !current.includes(String(it.id)));
  if (!cands.length) return null;
  return cands.sort((a, b) => itemValue(b, kit, { [need]: { intensity: 3 } }, rules, liveBonus) - itemValue(a, kit, { [need]: { intensity: 3 } }, rules, liveBonus))[0];
}
// Ядро из скейла героя: ботинки + 2 предмета, лучше всего подходящие его скейлу.
// Для керри это урон, для танка/саппорта — защита/полезность (их скейл = hp/cdr).
function coreFromScaling(kit, itemList, rules) {
  const coreScore = (it) => {
    let v = 0;
    for (const e of it.effects || []) {
      const m = rules.itemEffectNeeds[e];
      if (m?.scaling && kit.scaling.includes(m.scaling)) v += 3;
    }
    if (!fitsHero(it, kit)) v -= 20;
    return v;
  };
  const isBoots = (it) => (it.type || '').toLowerCase().includes('movement') || /boots|ботинк/i.test(it.name || '');
  const boots = itemList.filter(isBoots).sort((a, b) => coreScore(b) - coreScore(a))[0];
  const dmg = itemList.filter((it) => !isBoots(it) && fitsHero(it, kit)).sort((a, b) => coreScore(b) - coreScore(a));
  const out = [];
  if (boots) out.push(boots.id);
  for (const it of dmg) { if (out.length >= 3) break; out.push(it.id); }
  return out;
}
function orderBuild(build, items, kit, gameState) {
  const rank = (id) => {
    const it = items[id]; if (!it) return 50;
    const t = (it.type || '').toLowerCase(); const e = it.effects || [];
    if (t.includes('movement') || t.includes('roam') || t.includes('jungle') || /boots|ботинк/i.test(it.name || '')) return 0;
    if (kit.traits.includes('earlygame') && (e.includes('physAtk') || e.includes('magicPower'))) return 1;
    if (e.includes('armor') || e.includes('magicDef') || e.includes('hp')) return (gameState.goldDiff || 0) < 0 ? 2 : 4;
    if (e.includes('revive') || e.includes('stasis')) return 5;
    return 3;
  };
  return [...build].sort((a, b) => rank(a) - rank(b));
}
