// core/live.js — Слой 1: ЖИВЫЕ ДАННЫЕ. Клиент официального API Moonton
// (через открытый прокси Rone Arena, CORS *). Всё, что касается СИЛЫ героев,
// берётся отсюда и обновляется само: винрейты, контры из матчей, сборки топов,
// каталог предметов. Эффекты предметов парсятся из описаний в рантайме.
//
// В браузере (демо) и на Android (порт на Kotlin) логика одинаковая.

const BASE = 'https://arena.rone.dev/api';
const TTL = { catalog: 864e5, items: 864e5, stats: 216e5, counters: 216e5, builds: 216e5, trends: 216e5 };

const LANE_MAP = { roam: 'roam', mid: 'mid', gold: 'gold', exp: 'exp', jungle: 'jungle', support: 'roam' };
function mapLane(title) {
  const t = String(title || '').toLowerCase();
  if (t.includes('roam')) return 'roam';
  if (t.includes('mid')) return 'mid';
  if (t.includes('gold')) return 'gold';
  if (t.includes('exp')) return 'exp';
  if (t.includes('jung')) return 'jungle';
  return null;
}
const ROLE_SET = ['tank', 'support', 'fighter', 'assassin', 'mage', 'marksman'];
function mapRole(title) { const t = String(title || '').toLowerCase(); return ROLE_SET.find((r) => t.includes(r)) || null; }
const cms = (arr) => (arr || []).filter((x) => x && x.data);

import { RU_EMBLEMS, RU_TALENTS, RU_SPELLS, RU_ITEMS, ruName } from './ru-names.js';

export class ArenaClient {
  constructor({ lang = 'ru', rank = 'mythic', days = '7', cache = true } = {}) {
    this.lang = lang; this.rank = rank; this.days = days; this.cache = cache;
    this.lastFetch = null; this.online = false;
  }
  async _get(path, params = {}, ttlKey = 'stats') {
    const qs = new URLSearchParams({ lang: this.lang, ...params });
    const url = `${BASE}${path}?${qs}`;
    const ck = `coach:${url}`;
    if (this.cache) {
      try {
        const c = JSON.parse(localStorage.getItem(ck) || 'null');
        if (c && Date.now() - c.t < (TTL[ttlKey] || 216e5)) return c.v;
      } catch {}
    }
    const ctrl = new AbortController();
    const to = setTimeout(() => ctrl.abort(), 12000);
    try {
      const res = await fetch(url, { signal: ctrl.signal });
      clearTimeout(to);
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const json = await res.json();
      const records = (json?.data?.records || []).map((r) => r.data || r);
      this.online = true; this.lastFetch = Date.now();
      if (this.cache) { try { localStorage.setItem(ck, JSON.stringify({ t: Date.now(), v: records })); } catch {} }
      return records;
    } catch (e) {
      clearTimeout(to);
      try { const c = JSON.parse(localStorage.getItem(ck) || 'null'); if (c) return c.v; } catch {}
      throw e;
    }
  }

  // Каталог: id, имя, роли, линии, портрет.
  async catalog() {
    const recs = await this._get('/heroes/positions', { size: 200 }, 'catalog');
    return recs.map((d) => {
      const hd = d.hero?.data || {};
      const roles = cms(hd.sortid).map((x) => mapRole(x.data.sort_title)).filter(Boolean);
      const lanes = [...new Set(cms(hd.roadsort).map((x) => mapLane(x.data.road_sort_title)).filter(Boolean))];
      return { id: d.hero_id, name: hd.name, ru: hd.name, roles: roles.length ? roles : ['fighter'], lanes, head: hd.smallmap || hd.head || '' };
    }).filter((h) => h.id && h.name);
  }

  // Винрейт/пикрейт/банрейт по героям.
  async stats() {
    const recs = await this._get('/heroes/rank', { days: this.days, rank: this.rank, sort_field: 'win_rate', sort_order: 'desc', size: 200 }, 'stats');
    const out = {};
    for (const d of recs) {
      out[d.main_heroid] = { win: d.main_hero_win_rate || 0, pick: d.main_hero_appearance_rate || 0, ban: d.main_hero_ban_rate || 0, name: d.main_hero?.data?.name, head: d.main_hero?.data?.head };
    }
    return out;
  }

  // Контры врага E: [{id, inc}]. inc<0 => этот герой бьёт E (по данным Moonton).
  async counters(heroId) {
    const recs = await this._get(`/heroes/${heroId}/counters`, { days: this.days, rank: this.rank, size: 200 }, 'counters');
    const d = recs[0] || {};
    const all = [...(d.sub_hero || []), ...(d.sub_hero_last || [])];
    return all.map((x) => ({ id: x.heroid, inc: x.increase_win_rate || 0 })).filter((x) => x.id);
  }

  // Сборки топов: [{equipid[], win, pick, emblem, spell}].
  async builds(heroId, lane) {
    const recs = await this._get(`/academy/heroes/${heroId}/builds`, { lane, rank: this.rank, size: 10 }, 'builds');
    const d = recs[0] || {};
    return (d.build || []).map((b) => ({
      equipid: b.equipid || [],
      win: b.build_win_rate || 0,
      pick: b.build_pick_rate || 0,
      emblem: ruName(b.emblem?.data?.emblemname || b.emblem?.data?.emblemattr?.emblemname || null, RU_EMBLEMS),
      emblemId: b.emblem?.data?.emblemid || b.runeid || null,
      emblemIcon: b.emblem?.data?.attriicon || null,
      talents: b.new_rune_skill || [],
      spell: ruName(b.battleskill?.data?.__data?.skillname || null, RU_SPELLS),
      spellIcon: b.battleskill?.data?.__data?.skillicon || null,
    })).filter((b) => b.equipid.length);
  }

  // Каталог талантов: ключ — giftid (именно его отдаёт new_rune_skill в сборках).
  // tier (gifttiers) = слот таланта 1/2/3; icon = skillicon. Чтобы не гадать по номерам.
  async emblems() {
    const recs = await this._get('/academy/emblems', { size: 200 }, 'items');
    const map = {};
    for (const d of recs) {
      const sk = d.emblemskill || d;
      const id = d.giftid ?? sk.skillid;
      if (id != null) map[id] = { name: ruName(sk.skillname || d.emblemname, RU_TALENTS), desc: sk.skilldesc || sk.skilldesc_text || '', icon: sk.skillicon || '', tier: d.gifttiers || 0 };
    }
    return map;
  }

  // Каталог предметов с эффектами, распарсенными из описаний.
  async items() {
    const recs = await this._get('/academy/equipment/expanded', { size: 200 }, 'items');
    const out = {};
    for (const d of recs) {
      const effects = parseItemEffects(`${d.equiptips || ''} ${d.equipskilldesc || ''} ${d.equipskill1 || ''}`);
      out[d.equipid] = { id: d.equipid, name: d.equipname, ru: ruName(d.equipname, RU_ITEMS), type: (d.equiptypename || '').toLowerCase(), icon: d.equipicon || '', effects, raw: d.equiptips || '' };
    }
    return out;
  }

  // Тренды винрейта по дням — детектор бафов/нерфов без парсинга текста.
  async trends(heroId, days = '30') {
    const recs = await this._get(`/academy/heroes/${heroId}/trends`, { days, rank: this.rank, size: 40 }, 'trends');
    return recs.map((d) => ({ date: d.date, win: d.win_rate, pick: d.app_rate, ban: d.ban_rate })).filter((x) => x.date);
  }
}

// Парсер эффектов предметов из живых описаний (EN+RU). Никаких зашитых статов.
export function parseItemEffects(text) {
  const t = String(text || ''); const e = new Set();
  const has = (re) => re.test(t);
  if (has(/lifebane|heal\w*\s*(reduc|effect)|reduc\w*[^.]{0,30}(heal|regen|lifesteal)|снижа\w*[^.]{0,30}(лечен|исцелен|реген|вамп)/i)) e.add('antiheal');
  if (has(/physical defense|физическ\w* защит|броня/i)) e.add('armor');
  if (has(/magic defense|магическ\w* защит|magic resist/i)) e.add('magicDef');
  if (has(/physical pen|пробивани\w* брон|физ\w* проб/i)) e.add('physPen');
  if (has(/magic pen|маг\w* проб/i)) e.add('magicPen');
  if (has(/%\s*(of\s*)?(max\s*)?hp|%\s*от\s*(макс\s*)?hp|damage[^.]{0,20}%[^.]{0,10}hp/i)) e.add('percentHP');
  if (has(/true damage|истинн\w* урон/i)) e.add('trueDamage');
  if (has(/immune[^.]{0,20}physical|physical[^.]{0,20}immune|иммунитет[^.]{0,20}физ/i)) e.add('physImmunity');
  if (has(/magic[^.]{0,15}shield|shield[^.]{0,25}magic|щит[^.]{0,20}маг/i)) e.add('magicShield');
  if (has(/resurrect|revive|воскреш/i)) e.add('revive');
  if (has(/stasis|стазис|freeze[^.]{0,10}self|замороз/i)) e.add('stasis');
  if (has(/tenacity|control[^.]{0,15}(reduc|duration)|стойкост|сокращ\w*[^.]{0,15}контрол/i)) e.add('tenacity');
  if (has(/slow|замедл/i)) e.add('slow');
  if (has(/crit chance|шанс\w* крит|крит\w* шанс/i)) e.add('crit');
  if (has(/attack speed|скорост\w* атак/i)) e.add('attackSpeed');
  if (has(/physical attack|физическ\w* атак/i)) e.add('physAtk');
  if (has(/magic power|магическ\w* сил|маг\w* атак/i)) e.add('magicPower');
  if (has(/\+\s*\d+\s*hp|health|здоровь/i)) e.add('hp');
  if (has(/cooldown|cd reduction|перезаряд/i)) e.add('cdr');
  if (has(/spell vamp|спелл\w* вамп|маг\w* вамп/i)) e.add('spellVamp');
  if (has(/lifesteal|life steal|вампиризм|физ\w* вамп/i)) e.add('lifesteal');
  if (has(/mana|мана/i)) e.add('mana');
  if (has(/movement speed|скорост\w* движ/i)) e.add('moveSpeed');
  return [...e];
}
