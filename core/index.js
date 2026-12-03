// core/index.js — COACH Brain: фасад, связывающий три слоя.
// Демо и (позже) Android используют один и тот же контракт.
import { ArenaClient } from './live.js';
import { AccountClient, rankBracket } from './account.js';
import * as E from './engine.js';
import { applyDeltas, parsePatchNotes, detectTrendShift } from './patch.js';
import { funBuilds } from './fun.js';

// Все пять линий. Фан = сборки героя на всех линиях, КРОМЕ основной.
export const LANES = ['exp', 'gold', 'mid', 'jungle', 'roam'];

export class CoachBrain {
  constructor(opts = {}) {
    this.client = new ArenaClient(opts);
    this.account = new AccountClient({ lang: opts.lang || 'ru' });
    this.rules = null; this.traits = null; this.idx = null;
    this.catalog = []; this.stats = {}; this.items = {};
    this.online = false; this.source = 'snapshot'; this.patchApplied = [];
    this.rank = opts.rank || 'mythic';
    this.pool = []; this.personalize = false; this.profile = null;
    this.owned = null; this.ownedOnly = false; this._emblems = null;
    try { const o = JSON.parse(localStorage.getItem('coach:owned') || 'null'); if (Array.isArray(o)) this.owned = o; } catch {}
    // Купленные в текущем матче предметы: исключаются из рекомендаций сборки.
    this.bought = [];
    try { const b = JSON.parse(localStorage.getItem('coach:bought') || 'null'); if (Array.isArray(b)) this.bought = b.map(String); } catch {}
  }

  // Отметки купленных предметов (в матче). Купленное пропадает из рекомендаций.
  setBought(ids) { this.bought = ids ? [...new Set(ids.map(String))] : []; try { localStorage.setItem('coach:bought', JSON.stringify(this.bought)); } catch {} }
  addBought(id) { this.setBought([...this.bought, String(id)]); }
  removeBought(id) { this.setBought(this.bought.filter((x) => x !== String(id))); }
  clearBought() { this.setBought([]); }

  // Купленные герои: API не отдаёт статус покупки, поэтому список строится из
  // частых героев (сыгранные) + ручных отметок игрока. Хранится локально.
  setOwned(ids) { this.owned = ids ? [...ids] : null; try { localStorage.setItem('coach:owned', JSON.stringify(this.owned)); } catch {} }
  addOwned(id) { const s = new Set(this.owned || []); s.add(String(id)); this.setOwned([...s]); }
  removeOwned(id) { if (!this.owned) return; this.setOwned(this.owned.filter((x) => String(x) !== String(id))); }
  seedOwnedFromPool() { if (this.pool.length) this.setOwned([...new Set([...(this.owned || []), ...this.pool.map((p) => String(p.id))])]); }

  // ---- Аккаунт: персонализация под пул и ранг игрока ----
  async connectAccount(roleId, zoneId, vc) {
    await this.account.login(roleId, zoneId, vc);
    return this.loadAccountData();
  }
  async loadAccountData() {
    this.profile = await this.account.info();
    const bracket = rankBracket(this.profile?.rank_level);
    this.setRank(bracket);
    let sid = null;
    try { const sids = await this.account.season(); sid = sids[sids.length - 1] || sids[0] || null; } catch {}
    try { this.pool = sid ? await this.account.frequentHeroes(sid, 200) : []; } catch { this.pool = []; }
    this.personalize = true;
    await this.refresh();
    return { profile: this.profile, pool: this.pool, rank: this.rank };
  }
  restoreAccount() {
    if (this.account.loadSaved()) { this.loadAccountData().catch(() => {}); return true; }
    return false;
  }
  async disconnectAccount() { await this.account.logout(); this.pool = []; this.personalize = false; this.profile = null; }

  async init() {
    [this.rules, this.traits] = await Promise.all([
      fetch('/core/rules.json').then((r) => r.json()),
      fetch('/core/traits.json').then((r) => r.json()),
    ]);
    this.idx = E.buildTraitIndex(this.traits);
    await this.refresh();
    return this;
  }

  // Загрузка живых данных; при недоступности — офлайн-снимок.
  async refresh() {
    try {
      const [cat, stats, items] = await Promise.all([
        this.client.catalog(), this.client.stats(), this.client.items(),
      ]);
      if (cat.length) {
        this.catalog = cat; this.stats = stats; this.items = items;
        this.online = true; this.source = 'live'; this.fetchedAt = Date.now();
        return;
      }
      throw new Error('empty catalog');
    } catch (e) {
      const snap = await fetch('/data/snapshot.json').then((r) => r.json()).catch(() => null);
      if (snap) {
        this.catalog = snap.catalog || []; this.stats = snap.stats || {}; this.items = snap.items || {};
        this.online = false; this.source = 'snapshot'; this.fetchedAt = snap.fetchedAt || null;
      }
    }
  }

  byId(id) { return this.catalog.find((h) => String(h.id) === String(id)) || null; }
  search(q) {
    const n = E.norm(q);
    return this.catalog.filter((h) => E.norm(h.name).includes(n) || E.norm(h.ru).includes(n)).slice(0, 12);
  }
  setRank(rank) { this.rank = rank; this.client.rank = rank; }

  // Контрпики под вражеский драфт (мульти-роли + купленные + пул).
  async counters({ myLane, myLanes, enemies = [], allies = [] }) {
    const counters = {};
    await Promise.all(enemies.filter(Boolean).map(async (e) => {
      try { counters[e.id] = await this.client.counters(e.id); } catch { counters[e.id] = []; }
    }));
    return E.counterSuggestions({ myLane, myLanes, enemies, allies, catalog: this.catalog, stats: this.stats, counters, traits: this.traits, rules: this.rules, idx: this.idx, pool: this.personalize ? this.pool : [], owned: this.owned, ownedOnly: this.ownedOnly });
  }

  // Баны под мои роли (мульти-роли / генералист).
  bans({ myLane, myLanes }) {
    return E.banSuggestions({ myLane, myLanes, catalog: this.catalog, stats: this.stats, traits: this.traits, rules: this.rules, idx: this.idx });
  }

  // Подготовка героя ДО матча: эмблема, таланты, заклинание, ядро сборки.
  async prep(heroId) {
    const hero = this.byId(heroId); if (!hero) return null;
    const lane = (hero.lanes && hero.lanes[0]) || 'gold';
    let builds = []; try { builds = await this.client.builds(heroId, lane); } catch {}
    const top = [...builds].sort((a, b) => (b.pick || 0) - (a.pick || 0))[0] || null;
    if (!this._emblems) { try { this._emblems = await this.client.emblems(); } catch { this._emblems = {}; } }
    // Таланты — объекты с иконкой и слотом (tier 1/2/3), чтобы узнавать визуально, а не по номеру.
    const talents = (top?.talents || []).map((id) => {
      const t = this._emblems[id] || {};
      return { id, name: t.name || `талант ${id}`, icon: t.icon || '', tier: t.tier || 0, desc: t.desc || '' };
    }).sort((a, b) => (a.tier || 9) - (b.tier || 9));
    // Ядро ВЫЧИСЛЯЕТСЯ из параметров героя (не копия топ-сборки). Эмблема/таланты/
    // заклинание берём из живой агрегированной статистики — это данные по многим игрокам.
    const res = E.solveBuild({ myHero: hero, enemies: [], allies: [], gameState: {}, liveBuilds: builds, items: this.items, traits: this.traits, rules: this.rules, idx: this.idx });
    const items = res.items.map((e) => e.item).filter(Boolean);  // все 6 предметов сборки
    const rec = E.recommendEmblemSpell(hero, E.effectiveKit(hero, this.idx), {});
    return {
      hero, lane, source: 'computed',
      emblem: top?.emblem || rec.emblem, emblemIcon: top?.emblemIcon || null,
      spell: top?.spell || rec.spell, spellIcon: top?.spellIcon || null, win: top?.win || null,
      talents, items,
    };
  }

  // Фан-сборки под героя: ситуативные, из кита героя + состава врагов.
  fun(heroId, { enemies = [], gameState = {} } = {}) {
    const hero = this.byId(heroId); if (!hero) return [];
    return funBuilds(hero, { traits: this.traits, rules: this.rules, idx: this.idx, items: this.items, enemies, gameState });
  }

  // Фан по линиям: для каждой НЕ основной линии героя — его популярная сборка из живой статистики
  // (эмблема, таланты, заклинание, предметы). Основная линия — где у героя больше всего сборок (сумма пика).
  async lanePlans(heroId) {
    const hero = this.byId(heroId); if (!hero) return null;
    if (!this._emblems) { try { this._emblems = await this.client.emblems(); } catch { this._emblems = {}; } }
    const per = await Promise.all(LANES.map(async (lane) => {
      let builds = []; try { builds = await this.client.builds(heroId, lane); } catch {}
      return { lane, builds };
    }));
    const weight = (l) => l.builds.reduce((s, b) => s + (b.pick || 0), 0);
    const ranked = [...per].sort((a, b) => weight(b) - weight(a));
    const main = weight(ranked[0]) > 0 ? ranked[0].lane : (hero.lanes?.[0] || 'gold');
    const fan = per.filter((l) => l.lane !== main).map(({ lane, builds }) => {
      const top = [...builds].sort((a, b) => (b.pick || 0) - (a.pick || 0))[0];
      if (!top) return { lane, empty: true };
      const talents = (top.talents || []).map((id) => {
        const t = this._emblems[id] || {};
        return { id, name: t.name || `талант ${id}`, icon: t.icon || '', tier: t.tier || 0, desc: t.desc || '' };
      }).sort((a, b) => (a.tier || 9) - (b.tier || 9));
      return {
        lane, empty: false, win: top.win, pick: top.pick,
        emblem: top.emblem, emblemIcon: top.emblemIcon, spell: top.spell, spellIcon: top.spellIcon,
        talents, items: top.equipid.map((id) => this.items[id]).filter(Boolean),
      };
    });
    return { hero, main, fan };
  }

  // Полный дашборд аккаунта: все параметры, которые отдаёт API.
  async accountDashboard() {
    const a = this.account;
    const grab = async (fn) => { try { return await fn(); } catch (e) { return { error: e.message }; } };
    const sids = await grab(() => a.season());
    const sid = Array.isArray(sids) ? (sids[sids.length - 1] || sids[0]) : null;
    const [info, stats, frequent, matches, friends, privacy] = await Promise.all([
      grab(() => a.info()), grab(() => a.stats()),
      grab(() => sid ? a.frequentHeroes(sid, 15) : []),
      grab(() => sid ? a.matches(sid, 10) : { list: [] }),
      grab(() => a.friends()), grab(() => a.privacy()),
    ]);
    return { sid, sids, info, stats, frequent, matches, friends, privacy };
  }

  // Сборка под конкретный матч: ВЫЧИСЛЯЕТСЯ из параметров героя + угроз,
  // купленные предметы исключаются. Топ-сборка — только справка (reference).
  async build({ myHero, enemies = [], allies = [], gameState = {}, bought }) {
    let liveBuilds = [];
    const lane = (myHero?.lanes && myHero.lanes[0]) || 'gold';
    try { liveBuilds = await this.client.builds(myHero.id, lane); } catch {}
    const res = E.solveBuild({ myHero, enemies, allies, gameState, liveBuilds, items: this.items, traits: this.traits, rules: this.rules, idx: this.idx, bought: bought ?? this.bought });
    // Таланты: из той же топ-сборки статистики, что и эмблема (как в подготовке).
    res.talents = await this.talentsFor(liveBuilds);
    return res;
  }

  // Таланты (тиры 1→3) по самой популярной живой сборке героя.
  async talentsFor(liveBuilds) {
    if (!this._emblems) { try { this._emblems = await this.client.emblems(); } catch { this._emblems = {}; } }
    const top = [...(liveBuilds || [])].sort((a, b) => (b.pick || 0) - (a.pick || 0))[0] || null;
    return (top?.talents || []).map((id) => {
      const t = this._emblems[id] || {};
      return { id, name: t.name || `талант ${id}`, icon: t.icon || '', tier: t.tier || 0, desc: t.desc || '' };
    }).sort((a, b) => (a.tier || 9) - (b.tier || 9));
  }

  // Реакция на патч: наложить дельты (из парсера или вручную).
  applyPatch(deltas) {
    const { stats, applied } = applyDeltas(deltas, this.stats);
    this.stats = stats; this.patchApplied = applied;
    return applied;
  }
  parsePatch(text) { return parsePatchNotes(text, this.catalog); }
  resetPatch() { this.patchApplied = []; return this.refresh(); }

  // Детектор сдвига меты по трендам (для баннера патча).
  async trendShift(heroId) {
    try { return detectTrendShift(await this.client.trends(heroId, '30')); } catch { return { delta: 0, signal: 'stable' }; }
  }

  // Личный винрейт по героям пула (для панели аккаунта).
  async personalHeroStats() {
    const out = [];
    for (const p of this.pool.slice(0, 10)) {
      try { const s = await this.account.matchesByHero(p.id); out.push({ ...p, wr: s.wr, tc: s.tc || p.tc, wc: s.wc || p.wc }); }
      catch { out.push({ ...p, wr: p.tc ? p.wc / p.tc : null }); }
    }
    return out;
  }

  status() {
    return { online: this.online, source: this.source, fetchedAt: this.fetchedAt, heroes: this.catalog.length, rank: this.rank, patchApplied: this.patchApplied.length, account: this.account.connected, personalize: this.personalize, profile: this.profile };
  }
}
