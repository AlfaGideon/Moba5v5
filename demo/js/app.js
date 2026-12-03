import { CoachBrain } from '/core/index.js';
import { norm } from '/core/engine.js';

const $ = (s) => document.querySelector(s);
const brain = new CoachBrain({ lang: 'ru', rank: 'mythic', days: '7' });

const LANES = [['exp', 'EXP'], ['gold', 'Gold'], ['mid', 'Mid'], ['jungle', 'Лес'], ['roam', 'Роум']];
const state = {
  myLane: 'gold',
  enemies: [null, null, null, null, null],
  allies: [null, null, null, null],
  buildEnemies: [null, null, null, null, null],
  myHero: null,
  gameState: { minute: 10, goldDiff: 0, fedEnemy: '' },
  lastCounters: [], lastBuild: null,
};

// ---------- утилиты ----------
function findHero(...names) {
  for (const n of names) {
    const hit = brain.catalog.find((h) => norm(h.name) === norm(n) || norm(h.ru) === norm(n));
    if (hit) return hit;
    const s = brain.search(n); if (s.length) return s[0];
  }
  return null;
}
function portrait(h, cls = '') {
  if (h && h.head) return `<img class="${cls}" src="${h.head}" alt="" loading="lazy" onerror="this.outerHTML='<div class=ph>${(h.ru || h.name || '?')[0]}</div>'"/>`;
  return `<div class="ph ${cls}">${(h?.ru || h?.name || '?')[0] || '?'}</div>`;
}
const pct = (x) => (x * 100).toFixed(1) + '%';

// ---------- статус ----------
function renderStatus() {
  const s = brain.status();
  $('#statusDot').className = 'dot ' + (s.online ? 'live' : 'snap');
  const age = s.fetchedAt ? Math.round((Date.now() - s.fetchedAt) / 60000) : null;
  $('#statusText').textContent = s.online
    ? `LIVE · ${s.heroes} героев · ${age !== null ? age + ' мин назад' : 'только что'}${s.patchApplied ? ' · патч-дельты: ' + s.patchApplied : ''}`
    : `офлайн-снимок · ${s.heroes} героев (API недоступен)`;
}

// ---------- слоты героев ----------
function makeSlot(container, arr, i, withImg = true) {
  const wrap = document.createElement('div'); wrap.className = 'slot';
  const img = document.createElement('div'); img.className = 'slot-img';
  const inp = document.createElement('input');
  inp.className = 'hero-input'; inp.setAttribute('list', 'heroList');
  inp.placeholder = `герой ${i + 1}`;
  const sync = () => {
    const h = findHero(inp.value.trim());
    arr[i] = h || null;
    img.innerHTML = h ? portrait(h) : '';
    if (h) inp.value = h.ru || h.name;
    updateFedOptions();
  };
  inp.addEventListener('change', sync);
  wrap.append(img, inp); container.append(wrap);
  return { inp, sync, set: (h) => { arr[i] = h; inp.value = h ? (h.ru || h.name) : ''; img.innerHTML = h ? portrait(h) : ''; } };
}
let enemySlotCtl = [], allySlotCtl = [], buildEnemySlotCtl = [];

function buildSlots() {
  const es = $('#enemySlots'); es.innerHTML = ''; enemySlotCtl = [];
  for (let i = 0; i < 5; i++) enemySlotCtl.push(makeSlot(es, state.enemies, i));
  const as = $('#allySlots'); as.innerHTML = ''; allySlotCtl = [];
  for (let i = 0; i < 4; i++) allySlotCtl.push(makeSlot(as, state.allies, i));
  const bs = $('#buildEnemySlots'); bs.innerHTML = ''; buildEnemySlotCtl = [];
  for (let i = 0; i < 5; i++) buildEnemySlotCtl.push(makeSlot(bs, state.buildEnemies, i));
}
function updateFedOptions() {
  const sel = $('#fedEnemy'); const cur = sel.value;
  sel.innerHTML = '<option value="">нет</option>' + state.buildEnemies.filter(Boolean).map((h) => `<option value="${h.id}">${h.ru || h.name}</option>`).join('');
  sel.value = cur;
}

// ---------- рендер рекомендаций ----------
function suggCard(s, maxScore, kind) {
  const h = s.hero; const st = brain.stats[h.id] || {};
  const w = maxScore > 0 ? Math.max(6, (s.score / maxScore) * 100) : 6;
  const reasons = (s.reasons || []).map((r) => `<span class="reason ${/Moonton|винрейт/.test(r) ? 'live' : ''}">${r}</span>`).join('');
  const meta = kind === 'ban'
    ? `WR ${st.win ? pct(st.win) : '—'} · бан ${st.ban ? pct(st.ban) : '—'}`
    : `WR ${st.win ? pct(st.win) : '—'} · ${(h.roles || []).join('/')}`;
  return `<div class="sugg-item">${portrait(h)}<div class="si-body">
    <div class="si-top"><span class="si-name">${h.ru || h.name}</span><span class="si-score">${s.score.toFixed(1)}</span></div>
    <div class="si-meta">${meta}${s.kit && !s.kit.known ? ' · новый герой' : ''}</div>
    <div class="reasons">${reasons}</div><div class="bar"><i style="width:${w}%"></i></div></div></div>`;
}
async function renderDraft() {
  const enemies = state.enemies.filter(Boolean);
  if (!enemies.length) { $('#counterList').innerHTML = '<div class="empty">Добавь хотя бы одного врага.</div>'; $('#banList').innerHTML = ''; return; }
  $('#counterList').innerHTML = '<div class="empty">Считаю…</div>';
  const [counters, bans] = await Promise.all([
    brain.counters({ myLane: state.myLane, enemies, allies: state.allies.filter(Boolean) }),
    Promise.resolve(brain.bans({ myLane: state.myLane })),
  ]);
  state.lastCounters = counters;
  const top = counters.slice(0, 8); const max = top[0]?.score || 1;
  $('#counterList').innerHTML = top.length ? top.map((s) => suggCard(s, max, 'counter')).join('') : '<div class="empty">Нет подходящих героев под линию.</div>';
  const tb = bans.slice(0, 6); const mb = tb[0]?.score || 1;
  $('#banList').innerHTML = tb.map((s) => suggCard(s, mb, 'ban')).join('');
  updateBubble();
}

const ICON = { antiheal: '🩸', armor: '🛡', magicDef: '🔮', physPen: '🗡', magicPen: '✨', percentHP: '💥', trueDamage: '⚡', physImmunity: '🌪', magicShield: '🛡', revive: '♻️', stasis: '❄️', tenacity: '⛓', crit: '🎯', attackSpeed: '⚔️', physAtk: '🗡', magicPower: '🔮', hp: '❤️', cdr: '⏱', spellVamp: '🧛', lifesteal: '🧛', slow: '🐌', mana: '💧', moveSpeed: '👟' };
function itemCard(entry, i) {
  const it = entry.item || {};
  const situ = /→|лечение|урона|танк|бурст|контрол|раскорм|лейт/i.test(entry.reason || '');
  const img = it.icon ? `<img src="${it.icon}" alt="" onerror="this.outerHTML='<div class=iph>🎒</div>'"/>` : '<div class="iph">🎒</div>';
  return `<div class="item ${situ ? 'situ' : ''}"><span class="order">${i + 1}</span>${img}
    <div class="iname">${it.ru || it.name || '—'}</div><div class="ireason">${entry.reason || ''}</div></div>`;
}
async function renderBuild() {
  if (!state.myHero) { $('#buildList').innerHTML = '<div class="empty">Выбери своего героя.</div>'; return; }
  $('#buildList').innerHTML = '<div class="empty">Считаю сборку под матч…</div>';
  const res = await brain.build({ myHero: state.myHero, enemies: state.buildEnemies.filter(Boolean), allies: [], gameState: state.gameState });
  state.lastBuild = res;
  $('#buildSource').textContent = res.source === 'live' ? 'живое ядро топов + адаптация' : 'вычислено по скейлу и угрозам';
  const needs = Object.entries(res.needs || {}).map(([k, v]) => `<span class="chip"><b>${needRu(k)}</b> · ${v.why}</span>`).join('');
  $('#needsRow').innerHTML = needs || '<span class="note">Особых угроз нет — стандартное ядро.</span>';
  $('#buildList').innerHTML = res.items.map((e, i) => itemCard(e, i)).join('');
  $('#spellEmblem').innerHTML = `${res.spell ? `<span class="se">Заклинание: <b>${res.spell}</b></span>` : ''}${res.emblem ? `<span class="se">Эмблема: <b>${res.emblem}</b></span>` : ''}`;
  updateBubble();
}
const needRu = (k) => ({ antiHeal: 'Антихил', armor: 'Броня', magicDef: 'Маг. защита', physPen: 'Физ. пробой', magicPen: 'Маг. пробой', tankKill: 'Против танков', physImmunity: 'Иммун. к физ.', magicSurvive: 'Выжить от магов', tenacity: 'Стойкость', burstSurvive: 'Пережить бурст', lateSurvive: 'Лейт', kite: 'Кайт' }[k] || k);

// ---------- патч ----------
let parsedDeltas = [];
function renderDeltas() {
  $('#deltaList').innerHTML = parsedDeltas.length
    ? parsedDeltas.map((d) => `<div class="delta"><span class="${d.dir > 0 ? 'up' : 'down'}">${d.dir > 0 ? '▲ баф' : '▼ нерф'}</span><b>${d.hero}</b>${d.rework ? ' · реворк' : ''}<span class="note">${d.note || ''}</span></div>`).join('')
    : '<div class="empty">Дельты не найдены.</div>';
}
function renderPatchImpact(applied) {
  $('#patchImpact').innerHTML = applied.length
    ? applied.map((d) => { const h = brain.byId(d.heroId); const st = brain.stats[d.heroId] || {}; return `<div class="sugg-item">${portrait(h)}<div class="si-body"><div class="si-top"><span class="si-name">${d.hero}</span><span class="si-score">${d.dir > 0 ? '▲' : '▼'} WR ${st.win ? pct(st.win) : ''}</span></div><div class="reasons"><span class="reason ${d.dir > 0 ? 'live' : ''}">${d.note || (d.dir > 0 ? 'баф' : 'нерф')}</span></div></div></div>`; }).join('')
    : '<div class="empty">Примени дельты, чтобы увидеть эффект.</div>';
}

// ---------- плавающий виджет ----------
function updateBubble() {
  const tips = [];
  if (state.lastCounters.length) { const c = state.lastCounters[0]; tips.push(`<div class="tip">🎯 Пик: <b>${c.hero.ru || c.hero.name}</b><br>${c.reasons[0] || ''}</div>`); }
  if (state.lastBuild) { const situ = state.lastBuild.items.find((e) => /→/.test(e.reason || '')); if (situ) tips.push(`<div class="tip">🛠 Купи: <b>${situ.item?.ru || situ.item?.name}</b><br>${situ.reason}</div>`); }
  $('#bpBody').innerHTML = tips.join('') || 'Рассчитай драфт или сборку — подсказка появится здесь.';
}
function initBubble() {
  const b = $('#bubble'); const panel = $('#bubblePanel');
  let drag = null;
  b.addEventListener('pointerdown', (e) => { drag = { x: e.clientX, y: e.clientY, r: b.getBoundingClientRect(), moved: false }; b.setPointerCapture(e.pointerId); });
  b.addEventListener('pointermove', (e) => { if (!drag) return; const dx = e.clientX - drag.x, dy = e.clientY - drag.y; if (Math.abs(dx) + Math.abs(dy) > 4) drag.moved = true; b.style.right = 'auto'; b.style.bottom = 'auto'; b.style.left = Math.max(4, Math.min(innerWidth - 66, drag.r.left + dx)) + 'px'; b.style.top = Math.max(4, Math.min(innerHeight - 66, drag.r.top + dy)) + 'px'; });
  b.addEventListener('pointerup', () => { if (drag && !drag.moved) panel.classList.toggle('hidden'); drag = null; });
  $('#bpClose').addEventListener('click', () => panel.classList.add('hidden'));
}

// ---------- инициализация ----------
function populateDatalist() {
  $('#heroList').innerHTML = brain.catalog.map((h) => `<option value="${h.ru || h.name}">`).join('');
}
function initLanes() {
  const row = $('#laneRow'); row.innerHTML = '';
  for (const [id, label] of LANES) {
    const b = document.createElement('button'); b.className = 'lane' + (id === state.myLane ? ' active' : ''); b.textContent = label;
    b.onclick = () => { state.myLane = id; [...row.children].forEach((c) => c.classList.remove('active')); b.classList.add('active'); };
    row.append(b);
  }
}
function switchTab(name) {
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.tab === name));
  document.querySelectorAll('.panel').forEach((p) => p.classList.toggle('active', p.id === 'tab-' + name));
}

async function main() {
  await brain.init();
  populateDatalist(); renderStatus(); initLanes(); buildSlots(); initBubble();

  document.querySelectorAll('.tab').forEach((t) => t.addEventListener('click', () => switchTab(t.dataset.tab)));
  $('#refreshBtn').onclick = async () => { $('#statusText').textContent = 'обновляю…'; await brain.refresh(); populateDatalist(); renderStatus(); buildSlots(); };
  $('#rankSel').onchange = async (e) => { brain.setRank(e.target.value); await brain.refresh(); renderStatus(); };
  $('#calcDraft').onclick = renderDraft;
  $('#calcBuild').onclick = renderBuild;

  $('#myHero').addEventListener('change', (e) => { state.myHero = findHero(e.target.value.trim()); if (state.myHero) e.target.value = state.myHero.ru || state.myHero.name; });
  $('#minute').oninput = (e) => { state.gameState.minute = +e.target.value; $('#minuteVal').textContent = e.target.value; };
  $('#gold').oninput = (e) => { state.gameState.goldDiff = +e.target.value; $('#goldVal').textContent = +e.target.value === 0 ? 'равно' : (+e.target.value > 0 ? '+' : '') + e.target.value; };
  $('#fedEnemy').onchange = (e) => { state.gameState.fedEnemy = e.target.value; };

  $('#sampleDraft').onclick = () => {
    state.myLane = 'gold'; initLanes();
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

  $('#samplePatch').onclick = () => { $('#patchText').value = 'Патч 2.2.24:\nЛинг усилен: урон ульты увеличен на 12%.\nЭстес ослаблен: лечение снижено на 15%.\nХуфра усилен: радиус мяча увеличен.\nФанни ослаблена: урон кабелей снижен.\nЮ Чжун усилен: вампиризм в форме дракона повышен.'; };
  $('#parsePatch').onclick = () => { parsedDeltas = brain.parsePatch($('#patchText').value); renderDeltas(); };
  $('#applyPatch').onclick = () => { if (!parsedDeltas.length) parsedDeltas = brain.parsePatch($('#patchText').value); const applied = brain.applyPatch(parsedDeltas); renderPatchImpact(applied); renderStatus(); };
  $('#resetPatch').onclick = async () => { parsedDeltas = []; await brain.resetPatch(); renderDeltas(); renderPatchImpact([]); renderStatus(); };
  $('#trendBtn').onclick = async () => {
    const h = findHero($('#trendHero').value.trim()); if (!h) { $('#trendResult').innerHTML = '<div class="empty">Выбери героя.</div>'; return; }
    $('#trendResult').innerHTML = '<div class="empty">Загружаю тренд…</div>';
    const s = await brain.trendShift(h.id);
    const cls = s.signal === 'buff' ? 'buff' : s.signal === 'nerf' ? 'nerf' : '';
    $('#trendResult').innerHTML = `<div class="trend-box ${cls}"><b>${h.ru || h.name}</b>: ${s.signal === 'buff' ? '▲ баф' : s.signal === 'nerf' ? '▼ нерф' : '→ стабильно'} (${s.delta >= 0 ? '+' : ''}${s.delta.toFixed(2)} п.п. WR за неделю)<br><span class="note">${s.recent ? `WR сейчас ${(s.recent * 100).toFixed(1)}% → было ${(s.prior * 100).toFixed(1)}%` : 'мало данных (нужен live-режим)'}</span></div>`;
  };

  // ---- Аккаунт ----
  const accMsg = (t, ok = true) => { $('#accMsg').textContent = t; $('#accMsg').style.color = ok ? 'var(--mut)' : 'var(--bad)'; };
  async function renderAccount() {
    const st = brain.status();
    if (!st.account) { $('#accConnect').classList.remove('hidden'); $('#accConnected').classList.add('hidden'); $('#poolList').innerHTML = '<div class="empty">Подключи аккаунт, чтобы увидеть свой пул.</div>'; return; }
    $('#accConnect').classList.add('hidden'); $('#accConnected').classList.remove('hidden');
    const p = st.profile || {};
    $('#accProfile').innerHTML = `<div class="sugg-item">${p.avatar ? `<img src="${p.avatar}" alt=""/>` : '<div class="ph">👤</div>'}<div class="si-body"><div class="si-name">${p.name || 'Игрок'}</div><div class="si-meta">Уровень ${p.level || '—'} · ранг ${p.rank_level || '—'} · статистика под ранг: ${st.rank}</div></div></div>`;
    $('#personalize').checked = brain.personalize;
    $('#poolList').innerHTML = '<div class="empty">Загружаю личный винрейт…</div>';
    const stats = await brain.personalHeroStats();
    $('#poolList').innerHTML = stats.length ? stats.map((s) => {
      const h = brain.byId(s.id) || { name: s.name, ru: s.name, head: s.icon };
      const wr = s.wr != null ? pct(s.wr) : '—';
      return `<div class="sugg-item">${portrait(h)}<div class="si-body"><div class="si-top"><span class="si-name">${h.ru || h.name || s.name || s.id}</span><span class="si-score">WR ${wr}</span></div><div class="si-meta">${s.tc || 0} матчей · ${s.wc || 0} побед</div><div class="bar"><i style="width:${s.wr != null ? s.wr * 100 : 50}%"></i></div></div></div>`;
    }).join('') : '<div class="empty">Нет данных о частых героях за сезон.</div>';
  }
  $('#sendCode').onclick = async () => {
    const r = $('#roleId').value.trim(), z = $('#zoneId').value.trim();
    if (!r || !z) return accMsg('Введи Game ID и Server ID.', false);
    accMsg('Отправляю код…');
    try { await brain.account.sendCode(r, z); $('#vcRow').classList.remove('hidden'); accMsg('Код отправлен во внутриигровую почту (действует 5 минут).'); }
    catch (e) { accMsg('Не удалось отправить код: ' + e.message, false); }
  };
  $('#loginBtn').onclick = async () => {
    const r = $('#roleId').value.trim(), z = $('#zoneId').value.trim(), vc = $('#vc').value.trim();
    if (!vc) return accMsg('Введи код из почты.', false);
    accMsg('Вхожу…');
    try { await brain.connectAccount(r, z, vc); populateDatalist(); renderStatus(); await renderAccount(); accMsg('Аккаунт подключён. Рекомендации теперь учитывают твой пул и ранг.'); }
    catch (e) { accMsg('Ошибка входа: ' + e.message, false); }
  };
  $('#logoutBtn').onclick = async () => { await brain.disconnectAccount(); renderStatus(); renderAccount(); };
  $('#personalize').onchange = (e) => { brain.personalize = e.target.checked; };
  if (brain.restoreAccount()) { renderAccount(); }
}
main();
