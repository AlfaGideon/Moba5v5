import { CoachBrain } from '/core/index.js';
import { norm } from '/core/engine.js';

const $ = (s) => document.querySelector(s);
const brain = new CoachBrain({ lang: 'ru', rank: 'mythic', days: '7' });

const LANES = [['exp', 'Экспа'], ['gold', 'Голд'], ['mid', 'Мид'], ['jungle', 'Лес'], ['roam', 'Роум']];
const state = {
  myLanes: ['gold'], enemies: [null, null, null, null, null], allies: [null, null, null, null],
  buildEnemies: [null, null, null, null, null], funEnemies: [null, null, null, null, null], myHero: null,
  gameState: { minute: 10, goldDiff: 0, fedEnemy: '' }, lastCounters: [], lastBuild: null,
};

// ---------- утилиты ----------
const esc = (s) => String(s).replace(/[&<>]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c]));
const pct = (x) => (x * 100).toFixed(1) + '%';
function findHero(...names) {
  for (const n of names) {
    const hit = brain.catalog.find((h) => norm(h.name) === norm(n) || norm(h.ru) === norm(n));
    if (hit) return hit; const s = brain.search(n); if (s.length) return s[0];
  }
  return null;
}
function portrait(h, cls = '') {
  if (h && h.head) return `<img class="${cls}" src="${h.head}" alt="" loading="lazy" onerror="this.outerHTML='<div class=ph>${esc((h.ru || h.name || '?')[0])}</div>'"/>`;
  return `<div class="ph ${cls}">${esc((h?.ru || h?.name || '?')[0] || '?')}</div>`;
}
const rawJson = (obj) => `<details class="raw"><summary>Все поля (JSON)</summary><pre>${esc(JSON.stringify(obj, null, 2))}</pre></details>`;

function renderStatus() {
  const s = brain.status();
  $('#statusDot').className = 'dot ' + (s.online ? 'live' : 'snap');
  const age = s.fetchedAt ? Math.round((Date.now() - s.fetchedAt) / 60000) : null;
  $('#statusText').textContent = s.online
    ? `LIVE · ${s.heroes} героев · ${age !== null ? age + ' мин назад' : 'только что'}${s.account ? ' · 👤 аккаунт' : ''}${s.patchApplied ? ' · патч-дельты: ' + s.patchApplied : ''}`
    : `офлайн-снимок · ${s.heroes} героев`;
}

// ---------- слоты ----------
function makeSlot(container, arr, i) {
  const wrap = document.createElement('div'); wrap.className = 'slot';
  const img = document.createElement('div'); img.className = 'slot-img';
  const inp = document.createElement('input'); inp.className = 'hero-input'; inp.setAttribute('list', 'heroList'); inp.placeholder = `герой ${i + 1}`;
  const sync = () => { const h = findHero(inp.value.trim()); arr[i] = h || null; img.innerHTML = h ? portrait(h) : ''; if (h) inp.value = h.ru || h.name; updateFedOptions(); };
  inp.addEventListener('change', sync);
  wrap.append(img, inp); container.append(wrap);
  return { inp, set: (h) => { arr[i] = h; inp.value = h ? (h.ru || h.name) : ''; img.innerHTML = h ? portrait(h) : ''; } };
}
let enemySlotCtl = [], allySlotCtl = [], buildEnemySlotCtl = [], funEnemySlotCtl = [];
function buildSlots() {
  const es = $('#enemySlots'); es.innerHTML = ''; enemySlotCtl = []; for (let i = 0; i < 5; i++) enemySlotCtl.push(makeSlot(es, state.enemies, i));
  const as = $('#allySlots'); as.innerHTML = ''; allySlotCtl = []; for (let i = 0; i < 4; i++) allySlotCtl.push(makeSlot(as, state.allies, i));
  const bs = $('#buildEnemySlots'); bs.innerHTML = ''; buildEnemySlotCtl = []; for (let i = 0; i < 5; i++) buildEnemySlotCtl.push(makeSlot(bs, state.buildEnemies, i));
  const fs = $('#funEnemySlots'); fs.innerHTML = ''; funEnemySlotCtl = []; for (let i = 0; i < 5; i++) funEnemySlotCtl.push(makeSlot(fs, state.funEnemies, i));
}
// Иконка предмета (API отдаёт icon) — игроки узнают предметы визуально.
const itemImg = (it) => it && it.icon ? `<img class="iimg" src="${it.icon}" alt="" loading="lazy" onerror="this.outerHTML='<span class=iph>🎒</span>'"/>` : '<span class="iph">🎒</span>';
const tiny = (url) => url ? `<img class="timg" src="${url}" alt="" loading="lazy" onerror="this.style.display='none'"/>` : '';
const talentChips = (list) => (list && list.length) ? list.map((t) => `<span class="talent-chip" title="${esc(t.desc || t.name)}">${tiny(t.icon)}<span class="talent-tier">${t.tier || '•'}</span><span>${esc(t.name)}</span></span>`).join('') : '<span class="note">таланты появятся в live-режиме</span>';
const prepItem = (it, i) => `<span class="prep-item" title="${esc(it?.ru || it?.name || '')}">${itemImg(it)}<span>${i + 1}. ${esc(it?.ru || it?.name || '?')}</span></span>`;
function updateFedOptions() {
  const sel = $('#fedEnemy'); const cur = sel.value;
  sel.innerHTML = '<option value="">нет</option>' + state.buildEnemies.filter(Boolean).map((h) => `<option value="${h.id}">${h.ru || h.name}</option>`).join('');
  sel.value = cur;
}

// ---------- драфт ----------
function suggCard(s, maxScore, kind) {
  const h = s.hero; const st = brain.stats[h.id] || {};
  const w = maxScore > 0 ? Math.max(6, (s.score / maxScore) * 100) : 6;
  const reasons = (s.reasons || []).map((r) => `<span class="reason ${/Moonton|винрейт|пула/.test(r) ? 'live' : ''} ${/не куплен/.test(r) ? 'warn' : ''}">${esc(r)}</span>`).join('');
  const ownedBadge = s.owned === false ? '<span class="badge-unowned">не куплен</span>' : '';
  const meta = kind === 'ban' ? `WR ${st.win ? pct(st.win) : '—'} · бан ${st.ban ? pct(st.ban) : '—'}` : `WR ${st.win ? pct(st.win) : '—'} · ${(h.roles || []).join('/')}`;
  return `<div class="sugg-item">${portrait(h)}<div class="si-body">
    <div class="si-top"><span class="si-name">${esc(h.ru || h.name)} ${ownedBadge}</span><span class="si-score">${s.score.toFixed(1)}</span></div>
    <div class="si-meta">${meta}${s.kit && !s.kit.known ? ' · новый герой' : ''}</div>
    <div class="reasons">${reasons}</div><div class="bar"><i style="width:${w}%"></i></div></div></div>`;
}
async function renderDraft() {
  const enemies = state.enemies.filter(Boolean);
  if (!enemies.length) { $('#counterList').innerHTML = '<div class="empty">Добавь хотя бы одного врага.</div>'; $('#banList').innerHTML = ''; return; }
  $('#counterList').innerHTML = '<div class="empty">Считаю…</div>';
  brain.ownedOnly = $('#ownedOnly').checked;
  const [counters, bans] = await Promise.all([
    brain.counters({ myLanes: state.myLanes, enemies, allies: state.allies.filter(Boolean) }),
    Promise.resolve(brain.bans({ myLanes: state.myLanes })),
  ]);
  state.lastCounters = counters;
  const top = counters.slice(0, 8); const max = top[0]?.score || 1;
  $('#counterList').innerHTML = top.length ? top.map((s) => suggCard(s, max, 'counter')).join('') : '<div class="empty">Нет подходящих героев (проверь роли/фильтр купленных).</div>';
  const tb = bans.slice(0, 6); const mb = tb[0]?.score || 1;
  $('#banList').innerHTML = tb.map((s) => suggCard(s, mb, 'ban')).join('');
  updateBubble();
}

// ---------- сборка ----------
const ICON = { antiheal: '🩸', armor: '🛡', magicDef: '🔮', physPen: '🗡', magicPen: '✨', percentHP: '💥', trueDamage: '⚡', physImmunity: '🌪', magicShield: '🛡', revive: '♻️', stasis: '❄️', tenacity: '⛓', crit: '🎯', attackSpeed: '⚔️', physAtk: '🗡', magicPower: '🔮', hp: '❤️', cdr: '⏱', spellVamp: '🧛', lifesteal: '🧛', slow: '🐌', mana: '💧', moveSpeed: '👟' };
function itemCard(entry, i, buyable = true) {
  const it = entry.item || {};
  const situ = /→|лечение|урона|танк|бурст|контрол|раскорм|лейт/i.test(entry.reason || '');
  const img = it.icon ? `<img src="${it.icon}" alt="" onerror="this.outerHTML='<div class=iph>🎒</div>'"/>` : '<div class="iph">🎒</div>';
  const buy = buyable && it.id != null ? `<button class="buy-btn" data-buy="${it.id}" title="Отметить купленным">✓ куплено</button>` : '';
  return `<div class="item ${situ ? 'situ' : ''}"><span class="order">${i + 1}</span>${img}<div class="iname">${esc(it.ru || it.name || '—')}</div><div class="ireason">${esc(entry.reason || '')}</div>${buy}</div>`;
}
async function renderBuild() {
  if (!state.myHero) { $('#buildList').innerHTML = '<div class="empty">Выбери своего героя.</div>'; return; }
  $('#buildList').innerHTML = '<div class="empty">Считаю сборку под параметры героя и матч…</div>';
  const res = await brain.build({ myHero: state.myHero, enemies: state.buildEnemies.filter(Boolean), allies: [], gameState: state.gameState });
  state.lastBuild = res;
  $('#buildSource').textContent = 'вычислено из параметров героя + угроз (не копия топа)';
  $('#needsRow').innerHTML = Object.entries(res.needs || {}).map(([k, v]) => `<span class="chip"><b>${needRu(k)}</b> · ${esc(v.why)}</span>`).join('') || '<span class="note">Особых угроз нет — стандартное ядро.</span>';
  // Купленные предметы — отдельно, кликом возвращаются в рекомендации.
  $('#boughtRow').innerHTML = (res.bought || []).length
    ? '<span class="bought-label">Куплено:</span>' + res.bought.map((e) => `<button class="bought-chip" data-unbuy="${e.item.id}" title="Вернуть в рекомендации">${itemImg(e.item)}<span>${esc(e.item.ru || e.item.name)}</span> ✕</button>`).join('')
    : '';
  $('#buildList').innerHTML = res.items.map((e, i) => itemCard(e, i)).join('') || '<div class="empty">Все 6 предметов куплены — сборка завершена!</div>';
  const esSrc = res.emblemSpellSource === 'live' ? 'живой агрегат патча' : 'по роли героя';
  const tiny = (url) => url ? `<img class="timg" src="${url}" alt="" loading="lazy" onerror="this.style.display='none'"/>` : '';
  $('#spellEmblem').innerHTML = `<span class="se">${tiny(res.spellIcon)}⚔️ Заклинание: <b>${esc(res.spell || '—')}</b></span><span class="se">${tiny(res.emblemIcon)}🛡️ Эмблема: <b>${esc(res.emblem || '—')}</b> <span class="hint">(${esSrc})</span></span>`;
  $('#buildTalents').innerHTML = talentChips(res.talents);
  // Справка: чужая топ-сборка — скрыта по умолчанию, только по кнопке (не рекомендация).
  const ref = res.reference;
  if (ref && ref.items && ref.items.length) {
    $('#refWin').textContent = ref.win ? `WR ${(ref.win * 100).toFixed(0)}%${ref.pick ? ` · пикрейт ${(ref.pick * 100).toFixed(1)}%` : ''}` : '';
    $('#referenceList').innerHTML = ref.items.map((e, i) => itemCard(e, i, false)).join('');
    $('#refToggle').style.display = '';
  } else { $('#refToggle').style.display = 'none'; $('#referenceCard').style.display = 'none'; }
  // Клик «куплено» → предмет пропадает из рекомендаций и пересчёт.
  $('#buildList').querySelectorAll('[data-buy]').forEach((b) => b.onclick = () => { brain.addBought(b.dataset.buy); renderBuild(); });
  $('#boughtRow').querySelectorAll('[data-unbuy]').forEach((b) => b.onclick = () => { brain.removeBought(b.dataset.unbuy); renderBuild(); });
  updateBubble();
}
const needRu = (k) => ({ antiHeal: 'Антихил', armor: 'Броня', magicDef: 'Маг. защита', physPen: 'Физ. пробой', magicPen: 'Маг. пробой', tankKill: 'Против танков', physImmunity: 'Иммун. к физ.', magicSurvive: 'Выжить от магов', tenacity: 'Стойкость', burstSurvive: 'Пережить бурст', lateSurvive: 'Лейт', kite: 'Кайт' }[k] || k);

// ---------- подготовка ----------
async function prepCard(heroId) {
  const p = await brain.prep(heroId); if (!p) return '';
  const items = p.items.map((it, i) => prepItem(it, i)).join('');
  const tiny = (url) => url ? `<img class="timg" src="${url}" alt="" loading="lazy" onerror="this.style.display='none'"/>` : '';
  const talents = p.talents.length ? p.talents.map((t) => `<span class="talent-chip" title="${esc(t.desc || t.name)}">${tiny(t.icon)}<span class="talent-tier">${t.tier || '•'}</span><span>${esc(t.name)}</span></span>`).join('') : '<span class="note">таланты появятся в live-режиме</span>';
  return `<div class="prep-card">${portrait(p.hero)}<div class="pc-body">
    <div class="si-top"><span class="si-name">${esc(p.hero.ru || p.hero.name)} <span class="hint">${p.lane}</span></span><span class="si-score">${p.win ? 'WR ' + pct(p.win) : p.source}</span></div>
    <div class="pc-row"><span class="es-chip">${tiny(p.emblemIcon)}<b>Эмблема:</b> ${esc(p.emblem || '—')}</span> <span class="es-chip">${tiny(p.spellIcon)}<b>Заклинание:</b> ${esc(p.spell || '—')}</span></div>
    <div class="talents-row">${talents}</div>
    <div class="prep-items">${items || '<span class="note">ядро из параметров героя</span>'}</div>
  </div></div>`;
}
async function renderPrep(heroId) {
  $('#prepList').innerHTML = '<div class="empty">Готовлю карточку…</div>';
  $('#prepList').innerHTML = (await prepCard(heroId)) || '<div class="empty">Герой не найден.</div>';
}
async function renderPrepPool() {
  if (!brain.pool.length) { $('#prepList').innerHTML = '<div class="empty">Подключи аккаунт — пул появится автоматически. Или подготовь героя вручную.</div>'; return; }
  $('#prepList').innerHTML = '<div class="empty">Готовлю пул…</div>';
  const cards = await Promise.all(brain.pool.slice(0, 8).map((p) => prepCard(p.id)));
  $('#prepList').innerHTML = cards.join('');
}

// ---------- фан ----------
// Фан = сборки героя на НЕ основных линиях (по живой статистике каждой линии).
async function renderFun(heroId) {
  $('#funList').innerHTML = '<div class="empty">Смотрю сборки по линиям…</div>';
  const plans = await brain.lanePlans(heroId).catch(() => null);
  if (!plans) { $('#funList').innerHTML = '<div class="empty">Герой не найден или нет данных.</div>'; return; }
  const mainRu = (LANES.find(([id]) => id === plans.main) || [])[1] || plans.main;
  const head = `<div class="fun-kit"><span class="reason live">Основная линия: ${esc(mainRu)}</span> <span class="note">Ниже — сборки героя на остальных четырёх линиях.</span></div>`;
  $('#funList').innerHTML = head + plans.fan.map(funLaneCard).join('');
}
function funLaneCard(f) {
  const ru = (LANES.find(([id]) => id === f.lane) || [])[1] || f.lane;
  if (f.empty) return `<div class="fun-card"><div class="fun-head"><b>${esc(ru)}</b></div><p class="note">По этой линии в статистике почти нет игр — готовой сборки нет.</p></div>`;
  return `<div class="fun-card"><div class="fun-head"><b>${esc(ru)}</b><span class="fun-rating">винрейт ${pct(f.win)} · пик ${pct(f.pick)}</span></div>
    <div class="pc-row"><span class="es-chip">${tiny(f.emblemIcon)}<b>Эмблема:</b> ${esc(f.emblem || '—')}</span> <span class="es-chip">${tiny(f.spellIcon)}<b>Заклинание:</b> ${esc(f.spell || '—')}</span></div>
    <div class="talents-row">${talentChips(f.talents)}</div>
    <div class="prep-items">${f.items.map((it, i) => prepItem(it, i)).join('')}</div></div>`;
}

// ---------- карта / макро ----------
function renderMap() {
  const min = +$('#mapMinute').value;
  $('#mapMinuteVal').textContent = min;
  const phase = min < 5 ? 'ранняя игра (лейнинг)' : min < 12 ? 'мид-гейм (объекты и ротации)' : 'лейт-гейм (тимфайты)';
  $('#mapPhase').textContent = `Фаза: ${phase}`;
  const tips = [];
  if (min < 2) tips.push(['🐢 Черепаха', 'Появится в 2:00 — подготовь ротацию и вижн реки.']);
  if (min >= 2 && min < 8) tips.push(['🐢 Черепаха активна', 'Контести или трейди объект; не отдавай бесплатно.']);
  if (min >= 8) tips.push(['👹 Лорд', 'Доступен с 8:00 — контроль реки и вижн перед файтом.']);
  if (min >= 12) tips.push(['👹 Эволюционировавший Лорд', 'Группируйтесь, не деритесь поодиночке.']);
  if (min < 5) tips.push(['🌱 Лейнинг', 'Фарми и не умирай: первый предмет решает линию.']);
  if (min >= 5 && min < 12) tips.push(['🔄 Ротации', 'После пуша линии смещайся к объекту или на помощь союзнику.']);
  if (min >= 12) tips.push(['🛡 Лейт-гейм', 'Один файт решает игру: играй от вижна и не заходи первым без контроля.']);
  tips.push(['👁 Минимап', 'Враги пропали с карты = возможный ганг. Отходи под башню.']);
  const lanes = state.myLanes.includes('all') ? ['exp', 'gold', 'mid', 'jungle', 'roam'] : state.myLanes;
  const laneTips = {
    exp: 'EXP: трейдись после прокаста врага, зови лесника на ганг к 2:00.',
    gold: 'Gold: фарми безопасно, первый предмет — до первой драки за черепаху.',
    mid: 'Mid: пуш → ротация на черепаху/ганг; держи вижн кустов реки.',
    jungle: 'Лес: полный клир к 1:30 → ганг или черепаха; следи за таймингами бафа.',
    roam: 'Роум: вижн реки и кустов, прикрывай керри, открывай файт контролем.',
  };
  lanes.forEach((l) => { if (laneTips[l]) tips.push([' ' + l.toUpperCase(), laneTips[l]]); });
  $('#mapTips').innerHTML = tips.map(([t, b]) => `<div class="prep-card"><div class="pc-body"><b>${t}</b><div class="pc-row">${b}</div></div></div>`).join('');
}

// ---------- патч ----------
let parsedDeltas = [];
function renderDeltas() {
  $('#deltaList').innerHTML = parsedDeltas.length ? parsedDeltas.map((d) => `<div class="delta"><span class="${d.dir > 0 ? 'up' : 'down'}">${d.dir > 0 ? '▲ баф' : '▼ нерф'}</span><b>${esc(d.hero)}</b>${d.rework ? ' · реворк' : ''}<span class="note">${esc(d.note || '')}</span></div>`).join('') : '<div class="empty">Дельты не найдены.</div>';
}
function renderPatchImpact(applied) {
  $('#patchImpact').innerHTML = applied.length ? applied.map((d) => { const h = brain.byId(d.heroId); const st = brain.stats[d.heroId] || {}; return `<div class="sugg-item">${portrait(h)}<div class="si-body"><div class="si-top"><span class="si-name">${esc(d.hero)}</span><span class="si-score">${d.dir > 0 ? '▲' : '▼'} WR ${st.win ? pct(st.win) : ''}</span></div><div class="reasons"><span class="reason ${d.dir > 0 ? 'live' : ''}">${esc(d.note || (d.dir > 0 ? 'баф' : 'нерф'))}</span></div></div></div>`; }).join('') : '<div class="empty">Примени дельты, чтобы увидеть эффект.</div>';
}

// ---------- аккаунт + дашборд ----------
const accMsg = (t, ok = true) => { $('#accMsg').textContent = t; $('#accMsg').style.color = ok ? 'var(--mut)' : 'var(--bad)'; };
function kv(label, val) { return `<div class="kv"><span>${label}</span><b>${esc(val ?? '—')}</b></div>`; }
async function renderDashboard() {
  if (!brain.account.connected) { $('#dashboard').style.opacity = 0.4; return; }
  $('#dashboard').style.opacity = 1;
  const d = await brain.accountDashboard();
  const p = d.info || {};
  $('#dashProfile').innerHTML = `<div class="sugg-item">${p.avatar ? `<img src="${p.avatar}" alt=""/>` : '<div class="ph">👤</div>'}<div class="si-body"><div class="si-name">${esc(p.name || 'Игрок')}</div><div class="si-meta">ID ${esc(p.roleId)} · зона ${esc(p.zoneId)} · ${esc(p.reg_country)}</div></div></div>`
    + kv('Уровень', p.level) + kv('Текущий ранг', p.rank_level) + kv('Исторический ранг', p.history_rank_level) + rawJson(d.info);
  const s = d.stats || {}; const wr = s.tc ? (s.wc / s.tc) : null;
  const hl = [['hk', 'Рекорд убийств'], ['ma', 'Рекорд ассистов'], ['ms', 'Рекорд серии'], ['mdt', 'Рекорд урона'], ['mg', 'Рекорд золота'], ['mtd', 'Урон строениям'], ['mo', 'Любимый герой']];
  $('#dashStats').innerHTML = kv('Победы / Матчи', `${s.wc ?? '—'} / ${s.tc ?? '—'}`) + kv('Винрейт', wr != null ? pct(wr) : '—') + kv('MVP', s.mvpc) + kv('Серия побед', s.wsc)
    + hl.filter(([k]) => s[k]).map(([k, l]) => kv(l, s[k]?.v ?? s[k])).join('') + rawJson(d.stats);
  $('#dashSeason').innerHTML = kv('Текущий сезон (sid)', d.sid) + kv('Все сезоны', (d.sids || []).join(', ')) + rawJson(d.sids);
  const freq = Array.isArray(d.frequent) ? d.frequent : [];
  $('#dashFrequent').innerHTML = freq.length ? freq.map((f) => { const h = brain.byId(f.id) || { name: f.name, ru: f.name, head: f.icon }; const wr2 = f.tc ? f.wc / f.tc : null; return `<div class="sugg-item">${portrait(h)}<div class="si-body"><div class="si-top"><span class="si-name">${esc(h.ru || h.name || f.id)}</span><span class="si-score">WR ${wr2 != null ? pct(wr2) : '—'}</span></div><div class="si-meta">${f.tc} матчей · ${f.wc} побед</div></div></div>`; }).join('') + rawJson(d.frequent) : '<div class="empty">Нет данных.</div>';
  const matches = d.matches?.list || [];
  $('#dashMatches').innerHTML = matches.length ? matches.map((m) => { const h = brain.byId(m.hid) || { name: m.hid_e?.n, head: m.hid_e?.i2x }; const win = m.res === 1; return `<div class="match-row" data-bid="${m.bid}">${portrait(h)}<div class="si-body"><div class="si-top"><span class="si-name">${esc(h.ru || h.name || m.hid)}</span><span class="badge ${win ? 'win' : 'loss'}">${win ? 'Победа' : 'Поражение'}</span></div><div class="si-meta">KDA ${m.k}/${m.d}/${m.a} ${m.mvp ? '· MVP' : ''} · ${esc(m.bid_s || '')} · ${new Date((m.ts || 0) * 1000).toLocaleDateString('ru')}</div><div class="match-details"></div></div></div>`; }).join('') + rawJson(d.matches) : '<div class="empty">Нет матчей.</div>';
  document.querySelectorAll('.match-row').forEach((row) => row.addEventListener('click', async () => {
    const det = row.querySelector('.match-details'); if (det.innerHTML) { det.innerHTML = ''; return; }
    det.innerHTML = '<span class="note">Загружаю детали…</span>';
    try { const players = await brain.account.matchDetails(row.dataset.bid); det.innerHTML = (Array.isArray(players) ? players : []).map((pl) => `<div class="md-player">${esc(pl.rname || pl.rid)} · ${esc(pl.hid_e?.n || pl.hid)} · ${pl.k}/${pl.d}/${pl.a} ${pl.mvp ? 'MVP' : ''}</div>`).join('') + rawJson(players); }
    catch (e) { det.innerHTML = `<span class="note">Не удалось загрузить: ${esc(e.message)}</span>`; }
  }));
  const fr = d.friends?.fs || [];
  $('#dashFriends').innerHTML = fr.length ? fr.map((f) => kv(f.f?.n || f.frid, `вместе ${f.tbc ?? '—'} матчей, ${f.twc ?? '—'} побед`)).join('') + rawJson(d.friends) : '<div class="empty">Список друзей пуст или скрыт.</div>' + rawJson(d.friends);
  $('#dashPrivacy').innerHTML = rawJson(d.privacy);
}
function renderOwnedGrid(filter = '') {
  const n = norm(filter);
  const mode = $('#rosterFilter')?.value || 'all';
  const owned = new Set((brain.owned || []).map(String));
  const played = new Map((brain.pool || []).map((p) => [String(p.id), p]));
  const match = (h) => !n || norm(h.name).includes(n) || norm(h.ru).includes(n);
  const all = brain.catalog.filter(match);
  const byRu = (a, b) => (a.ru || a.name).localeCompare(b.ru || b.name, 'ru');
  let playedList = all.filter((h) => played.has(String(h.id)))
    .sort((a, b) => (played.get(String(b.id)).tc || 0) - (played.get(String(a.id)).tc || 0));
  let unplayed = all.filter((h) => !played.has(String(h.id))).sort(byRu);
  if (mode === 'played') unplayed = [];
  if (mode === 'unplayed') playedList = [];
  if (mode === 'owned') { playedList = playedList.filter((h) => owned.has(String(h.id))); unplayed = unplayed.filter((h) => owned.has(String(h.id))); }
  const chip = (h) => {
    const id = String(h.id), p = played.get(id), on = owned.has(id);
    const meta = p && p.tc ? `<small>${p.tc} м · ${Math.round(100 * (p.wc || 0) / p.tc)}%</small>` : '';
    return `<button class="owned-chip roster-chip ${on ? 'on' : ''}" data-id="${esc(id)}">${portrait(h)}<span>${esc(h.ru || h.name)}</span>${meta}</button>`;
  };
  $('#ownedCount').textContent = `Всего героев: ${brain.catalog.length} · сыгранных: ${played.size} · отмечено «есть»: ${owned.size}`;
  $('#rosterPlayed').innerHTML = playedList.map(chip).join('') || '<div class="empty">Нет сыгранных героев в этом фильтре.</div>';
  $('#rosterUnplayed').innerHTML = unplayed.map(chip).join('') || '<div class="empty">Нет героев в этом фильтре.</div>';
  document.querySelectorAll('.roster-chip').forEach((b) => b.addEventListener('click', () => {
    const id = b.dataset.id;
    const on = (brain.owned || []).map(String).includes(id);
    if (on) brain.removeOwned(id); else brain.addOwned(id);
    renderOwnedGrid($('#ownedSearch').value);
  }));
}
async function renderAccount() {
  const st = brain.status();
  if (!st.account) { $('#accConnect').classList.remove('hidden'); $('#accConnected').classList.add('hidden'); $('#dashboard').style.opacity = 0.4; renderOwnedGrid($('#ownedSearch').value); return; }
  $('#accConnect').classList.add('hidden'); $('#accConnected').classList.remove('hidden');
  const p = st.profile || {};
  $('#accProfile').innerHTML = `<div class="sugg-item">${p.avatar ? `<img src="${p.avatar}" alt=""/>` : '<div class="ph">👤</div>'}<div class="si-body"><div class="si-name">${esc(p.name || 'Игрок')}</div><div class="si-meta">Уровень ${p.level || '—'} · ранг ${p.rank_level || '—'} · статистика: ${st.rank}</div></div></div>`;
  $('#personalize').checked = brain.personalize;
  renderOwnedGrid($('#ownedSearch').value);
  await renderDashboard();
}

// ---------- пузырь ----------
function updateBubble() {
  const tips = [];
  if (state.lastCounters.length) { const c = state.lastCounters[0]; tips.push(`<div class="tip">🎯 Пик: <b>${esc(c.hero.ru || c.hero.name)}</b><br>${esc(c.reasons[0] || '')}</div>`); }
  if (state.lastBuild) { const situ = state.lastBuild.items.find((e) => /→/.test(e.reason || '')); if (situ) tips.push(`<div class="tip">🛠 Купи: <b>${esc(situ.item?.ru || situ.item?.name)}</b><br>${esc(situ.reason)}</div>`); }
  $('#bpBody').innerHTML = tips.join('') || 'Рассчитай драфт или сборку — подсказка появится здесь.';
}
function initBubble() {
  const b = $('#bubble'); const panel = $('#bubblePanel'); let drag = null;
  b.addEventListener('pointerdown', (e) => { drag = { x: e.clientX, y: e.clientY, r: b.getBoundingClientRect(), moved: false }; b.setPointerCapture(e.pointerId); });
  b.addEventListener('pointermove', (e) => { if (!drag) return; const dx = e.clientX - drag.x, dy = e.clientY - drag.y; if (Math.abs(dx) + Math.abs(dy) > 4) drag.moved = true; b.style.right = 'auto'; b.style.bottom = 'auto'; b.style.left = Math.max(4, Math.min(innerWidth - 66, drag.r.left + dx)) + 'px'; b.style.top = Math.max(4, Math.min(innerHeight - 66, drag.r.top + dy)) + 'px'; });
  b.addEventListener('pointerup', () => { if (drag && !drag.moved) panel.classList.toggle('hidden'); drag = null; });
  $('#bpClose').addEventListener('click', () => panel.classList.add('hidden'));
}

// ---------- роли ----------
function renderLaneState() {
  const gen = state.myLanes.includes('all');
  $('#generalistBtn').classList.toggle('active', gen);
  document.querySelectorAll('#laneRow .lane').forEach((b) => b.classList.toggle('active', !gen && state.myLanes.includes(b.dataset.lane)));
}
function initLanes() {
  const row = $('#laneRow'); row.innerHTML = '';
  for (const [id, label] of LANES) {
    const b = document.createElement('button'); b.className = 'lane'; b.textContent = label; b.dataset.lane = id;
    b.onclick = () => { state.myLanes = state.myLanes.filter((x) => x !== 'all'); const i = state.myLanes.indexOf(id); if (i >= 0) state.myLanes.splice(i, 1); else state.myLanes.push(id); if (!state.myLanes.length) state.myLanes = ['all']; renderLaneState(); };
    row.append(b);
  }
  $('#generalistBtn').onclick = () => { state.myLanes = ['all']; renderLaneState(); };
  renderLaneState();
}
function switchTab(name) {
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.tab === name));
  document.querySelectorAll('.panel').forEach((p) => p.classList.toggle('active', p.id === 'tab-' + name));
}
function populateDatalist() { $('#heroList').innerHTML = brain.catalog.map((h) => `<option value="${esc(h.ru || h.name)}">`).join(''); }

// ---------- сетка героев картинками (без опечаток в названиях) ----------
let heroGridPick = null;
function renderHeroGrid(filter = '') {
  const q = norm(filter);
  const heroes = brain.catalog.filter((h) => !q || norm(h.ru).includes(q) || norm(h.name).includes(q));
  $('#heroGrid').innerHTML = heroes.map((h) => `<div class="hero-cell" data-id="${h.id}">${portrait(h)}<span>${esc(h.ru || h.name)}</span></div>`).join('');
  $('#heroGrid').querySelectorAll('.hero-cell').forEach((c) => c.onclick = () => {
    const h = brain.byId(c.dataset.id); closeHeroGrid(); if (h && heroGridPick) heroGridPick(h);
  });
}
function openHeroGrid(onPick) { heroGridPick = onPick; $('#heroGridFilter').value = ''; renderHeroGrid(''); $('#heroGridModal').classList.add('open'); }
function closeHeroGrid() { $('#heroGridModal').classList.remove('open'); heroGridPick = null; }

async function main() {
  await brain.init();
  populateDatalist(); renderStatus(); initLanes(); buildSlots(); initBubble(); renderOwnedGrid('');

  document.querySelectorAll('.tab').forEach((t) => t.addEventListener('click', () => switchTab(t.dataset.tab)));
  $('#refreshBtn').onclick = async () => { $('#statusText').textContent = 'обновляю…'; await brain.refresh(); populateDatalist(); renderStatus(); buildSlots(); renderOwnedGrid($('#ownedSearch').value); };
  $('#rankSel').onchange = async (e) => { brain.setRank(e.target.value); await brain.refresh(); renderStatus(); };
  $('#calcDraft').onclick = renderDraft;
  $('#ownedOnly').onchange = () => { if (state.enemies.some(Boolean)) renderDraft(); };
  // сетка героев картинками
  $('#heroGridClose').onclick = closeHeroGrid;
  $('#heroGridModal').onclick = (e) => { if (e.target.id === 'heroGridModal') closeHeroGrid(); };
  $('#heroGridFilter').oninput = (e) => renderHeroGrid(e.target.value);
  $('#myHeroGridBtn').onclick = () => openHeroGrid((h) => { state.myHero = h; $('#myHero').value = h.ru || h.name; renderBuild(); });
  $('#prepHeroGridBtn').onclick = () => openHeroGrid((h) => { $('#prepHero').value = h.ru || h.name; renderPrep(h.id); });
  $('#funHeroGridBtn').onclick = () => openHeroGrid((h) => { $('#funHero').value = h.ru || h.name; renderFun(h.id); });

  $('#calcBuild').onclick = renderBuild;
  $('#clearBought').onclick = () => { brain.clearBought(); if (state.myHero) renderBuild(); };
  $('#refToggle').onclick = () => { const c = $('#referenceCard'); c.style.display = c.style.display === 'none' ? '' : 'none'; };
  $('#myHero').addEventListener('change', (e) => { state.myHero = findHero(e.target.value.trim()); if (state.myHero) e.target.value = state.myHero.ru || state.myHero.name; });
  $('#minute').oninput = (e) => { state.gameState.minute = +e.target.value; $('#minuteVal').textContent = e.target.value; };
  $('#gold').oninput = (e) => { state.gameState.goldDiff = +e.target.value; $('#goldVal').textContent = +e.target.value === 0 ? 'равно' : (+e.target.value > 0 ? '+' : '') + e.target.value; };
  $('#fedEnemy').onchange = (e) => { state.gameState.fedEnemy = e.target.value; };

  $('#sampleDraft').onclick = () => {
    state.myLanes = ['gold']; renderLaneState();
    const en = ['Тигрил', 'Линг', 'Валентина', 'Ю Чжун', 'Эстес'].map((n) => findHero(n));
    const al = ['Франко', 'Фредринн', 'Фарса', 'Теризла'].map((n) => findHero(n));
    enemySlotCtl.forEach((c, i) => c.set(en[i] || null)); allySlotCtl.forEach((c, i) => c.set(al[i] || null));
    renderDraft();
  };
  $('#sampleBuild').onclick = () => {
    state.myHero = findHero('Броди'); $('#myHero').value = state.myHero ? (state.myHero.ru || state.myHero.name) : 'Броди';
    const en = ['Эстес', 'Линг', 'Валентина', 'Ю Чжун', 'Мелисса'].map((n) => findHero(n));
    buildEnemySlotCtl.forEach((c, i) => c.set(en[i] || null)); updateFedOptions();
    state.gameState = { minute: 12, goldDiff: 0, fedEnemy: '' }; $('#minute').value = 12; $('#minuteVal').textContent = '12'; $('#gold').value = 0; $('#goldVal').textContent = 'равно';
    renderBuild();
  };

  // подготовка
  $('#prepBtn').onclick = () => { const h = findHero($('#prepHero').value.trim()); if (h) renderPrep(h.id); else $('#prepList').innerHTML = '<div class="empty">Выбери героя.</div>'; };
  $('#prepPoolBtn').onclick = renderPrepPool;
  // фан
  $('#funBtn').onclick = () => { const h = findHero($('#funHero').value.trim()); if (h) renderFun(h.id); else $('#funList').innerHTML = '<div class="empty">Выбери героя.</div>'; };
  $('#funRandomBtn').onclick = () => { const h = brain.catalog[Math.floor(Math.random() * brain.catalog.length)]; $('#funHero').value = h.ru || h.name; renderFun(h.id); };
  // карта
  $('#mapMinute').oninput = renderMap; renderMap();

  // патч
  $('#samplePatch').onclick = () => { $('#patchText').value = 'Патч 2.2.24:\nЛинг усилен: урон ульты увеличен на 12%.\nЭстес ослаблен: лечение снижено на 15%.\nХуфра усилен: радиус мяча увеличен.\nФанни ослаблена: урон кабелей снижен.\nЮ Чжун усилен: вампиризм повышен.'; };
  $('#parsePatch').onclick = () => { parsedDeltas = brain.parsePatch($('#patchText').value); renderDeltas(); };
  $('#applyPatch').onclick = () => { if (!parsedDeltas.length) parsedDeltas = brain.parsePatch($('#patchText').value); const applied = brain.applyPatch(parsedDeltas); renderPatchImpact(applied); renderStatus(); };
  $('#resetPatch').onclick = async () => { parsedDeltas = []; await brain.resetPatch(); renderDeltas(); renderPatchImpact([]); renderStatus(); };
  $('#trendBtn').onclick = async () => {
    const h = findHero($('#trendHero').value.trim()); if (!h) { $('#trendResult').innerHTML = '<div class="empty">Выбери героя.</div>'; return; }
    $('#trendResult').innerHTML = '<div class="empty">Загружаю тренд…</div>';
    const s = await brain.trendShift(h.id); const cls = s.signal === 'buff' ? 'buff' : s.signal === 'nerf' ? 'nerf' : '';
    $('#trendResult').innerHTML = `<div class="trend-box ${cls}"><b>${esc(h.ru || h.name)}</b>: ${s.signal === 'buff' ? '▲ баф' : s.signal === 'nerf' ? '▼ нерф' : '→ стабильно'} (${s.delta >= 0 ? '+' : ''}${s.delta.toFixed(2)} п.п.)<br><span class="note">${s.recent ? `WR ${(s.recent * 100).toFixed(1)}% → было ${(s.prior * 100).toFixed(1)}%` : 'мало данных (нужен live)'}</span></div>`;
  };

  // аккаунт
  $('#sendCode').onclick = async () => { const r = $('#roleId').value.trim(), z = $('#zoneId').value.trim(); if (!r || !z) return accMsg('Введи Game ID и Server ID.', false); accMsg('Отправляю код…'); try { await brain.account.sendCode(r, z); $('#vcRow').classList.remove('hidden'); accMsg('Код отправлен во внутриигровую почту (5 минут).'); } catch (e) { accMsg('Не удалось: ' + e.message, false); } };
  $('#loginBtn').onclick = async () => { const r = $('#roleId').value.trim(), z = $('#zoneId').value.trim(), vc = $('#vc').value.trim(); if (!vc) return accMsg('Введи код.', false); accMsg('Вхожу…'); try { await brain.connectAccount(r, z, vc); populateDatalist(); renderStatus(); await renderAccount(); accMsg('Аккаунт подключён.'); } catch (e) { accMsg('Ошибка входа: ' + e.message, false); } };
  $('#logoutBtn').onclick = async () => { await brain.disconnectAccount(); renderStatus(); renderAccount(); };
  $('#personalize').onchange = (e) => { brain.personalize = e.target.checked; };
  $('#refreshDash').onclick = renderDashboard;
  $('#ownedSearch').oninput = (e) => renderOwnedGrid(e.target.value);
  $('#rosterFilter').onchange = () => renderOwnedGrid($('#ownedSearch').value);
  $('#markPlayed').onclick = () => { brain.setOwned([...new Set([...(brain.owned || []), ...brain.pool.map((p) => String(p.id))])]); renderOwnedGrid($('#ownedSearch').value); };
  if (brain.restoreAccount()) { setTimeout(renderAccount, 500); }
}
main();
