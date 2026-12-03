// core/index.js — COACH Brain: фасад, связывающий три слоя.
// Демо и (позже) Android используют один и тот же контракт.
import { ArenaClient } from './live.js';
import * as E from './engine.js';
import { applyDeltas, parsePatchNotes, detectTrendShift } from './patch.js';

export class CoachBrain {
  constructor(opts = {}) {
    this.client = new ArenaClient(opts);
    this.rules = null; this.traits = null; this.idx = null;
    this.catalog = []; this.stats = {}; this.items = {};
    this.online = false; this.source = 'snapshot'; this.patchApplied = [];
    this.rank = opts.rank || 'mythic';
  }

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

  // Контрпики под вражеский драфт.
  async counters({ myLane, enemies = [], allies = [] }) {
    const counters = {};
    await Promise.all(enemies.filter(Boolean).map(async (e) => {
      try { counters[e.id] = await this.client.counters(e.id); } catch { counters[e.id] = []; }
    }));
    return E.counterSuggestions({ myLane, enemies, allies, catalog: this.catalog, stats: this.stats, counters, traits: this.traits, rules: this.rules, idx: this.idx });
  }

  // Баны под мою роль/линию.
  bans({ myLane }) {
    return E.banSuggestions({ myLane, catalog: this.catalog, stats: this.stats, traits: this.traits, rules: this.rules, idx: this.idx });
  }

  // Сборка под конкретный матч.
  async build({ myHero, enemies = [], allies = [], gameState = {} }) {
    let liveBuilds = [];
    const lane = (myHero?.lanes && myHero.lanes[0]) || 'gold';
    try { liveBuilds = await this.client.builds(myHero.id, lane); } catch {}
    return E.solveBuild({ myHero, enemies, allies, gameState, liveBuilds, items: this.items, traits: this.traits, rules: this.rules, idx: this.idx });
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

  status() {
    return { online: this.online, source: this.source, fetchedAt: this.fetchedAt, heroes: this.catalog.length, rank: this.rank, patchApplied: this.patchApplied.length };
  }
}
