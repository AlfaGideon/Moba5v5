// core/account.js — АККАНТ MOONTON. Официальный шлюз аккаунта (через Rone Arena).
// Вход: role_id + zone_id → код во внутриигровой почте → JWT. Никаких паролей.
// Даёт: профиль/ранг, частые герои, винрейт по героям, историю матчей, сезон.
// Это слой ПЕРСОНАЛИЗАЦИИ: рекомендации подстраиваются под пул и ранг игрока.
//.Live-матч в реальном времени публичного API не имеет — его читает захват экрана.

const BASE = 'https://arena.rone.dev/api';

export class AccountClient {
  constructor({ lang = 'ru' } = {}) { this.lang = lang; this.jwt = null; this.profile = null; }
  _headers(auth = false) {
    const h = { 'Content-Type': 'application/json' };
    if (auth && this.jwt) h.Authorization = `Bearer ${this.jwt}`;
    return h;
  }
  async _req(method, path, { body, auth = false, params = {} } = {}) {
    const qs = new URLSearchParams({ lang: this.lang, ...params });
    const url = `${BASE}${path}${method === 'GET' ? '?' + qs : ''}`;
    const res = await fetch(url, { method, headers: this._headers(auth), body: body ? JSON.stringify(body) : undefined });
    const json = await res.json().catch(() => ({}));
    if (!res.ok || (json.code !== undefined && json.code !== 0)) throw new Error(json.msg || json.message || `HTTP ${res.status}`);
    return json;
  }
  restore(jwt) { this.jwt = jwt || null; }
  get connected() { return !!this.jwt; }

  // 1) Запросить код во внутриигровую почту (действует 5 минут).
  async sendCode(roleId, zoneId) { return this._req('POST', '/user/auth/send-vc', { body: { role_id: +roleId, zone_id: +zoneId } }); }
  // 2) Войти по коду → JWT.
  async login(roleId, zoneId, vc) {
    const j = await this._req('POST', '/user/auth/login', { body: { role_id: +roleId, zone_id: +zoneId, vc: +vc } });
    this.jwt = j?.data?.jwt || j?.data?.token || null;
    if (!this.jwt) throw new Error('Не получен JWT');
    try { localStorage.setItem('coach:jwt', this.jwt); localStorage.setItem('coach:role', `${roleId}:${zoneId}`); } catch {}
    return j.data;
  }
  async logout() { try { await this._req('POST', '/user/auth/logout', { auth: true }); } catch {} this.jwt = null; this.profile = null; try { localStorage.removeItem('coach:jwt'); } catch {} }
  loadSaved() { try { this.jwt = localStorage.getItem('coach:jwt'); } catch {} return this.connected; }

  // Профиль: имя, аватар, уровень, ранг.
  async info() { const j = await this._req('GET', '/user/info', { auth: true }); this.profile = j?.data || {}; return this.profile; }
  // Список сезонов → текущий sid.
  async season() { const j = await this._req('GET', '/user/season', { auth: true }); return j?.data?.sids || []; }
  // Частые герои за сезон.
  async frequentHeroes(sid, limit = 15) {
    const j = await this._req('GET', '/user/heroes/frequent', { auth: true, params: { sid, limit } });
    const list = j?.data?.result || j?.data?.list || j?.data?.heroes || j?.data?.records || [];
    return list.map((x) => ({ id: x.hid ?? x.hid_e?.id, name: x.hid_e?.n, icon: x.hid_e?.i2x || x.hid_e?.ix, tc: x.tc || 0, wc: x.wc || 0, bs: x.bs, mr: x.mr, mrp: x.mrp, p: x.p, raw: x })).filter((x) => x.id);
  }
  // Винрейт по конкретному герою.
  async matchesByHero(heroId, sid) {
    const j = await this._req('GET', `/user/matches/hero/${heroId}`, { auth: true, params: sid ? { sid } : {} });
    const d = j?.data || {}; const hi = d.hi || d;
    return { hid: hi.hid, tc: hi.tc || 0, wc: hi.wc || 0, wr: hi.tc ? (hi.wc / hi.tc) : null, raw: d };
  }
  // История матчей (курсорная пагинация).
  async matches(sid, limit = 10, lastCursor) {
    const params = { sid, limit }; if (lastCursor) params.last_cursor = lastCursor;
    const j = await this._req('GET', '/user/matches', { auth: true, params });
    return { list: j?.data?.result || j?.data?.list || j?.data?.records || [], pageInfo: j?.data?.pageInfo || {}, raw: j?.data };
  }
  async stats() { const j = await this._req('GET', '/user/stats', { auth: true }); return j?.data || {}; }
  // Детали матча (все 10 игроков, предметы, KDA).
  async matchDetails(bid) { const j = await this._req('GET', `/user/matches/${bid}`, { auth: true }); return j?.data?.result || j?.data || []; }
  // Друзья.
  async friends() { const j = await this._req('GET', '/user/friends', { auth: true }); return j?.data || {}; }
  // Настройки приватности.
  async privacy() { const j = await this._req('GET', '/user/privacy/settings', { auth: true }); return j?.data || {}; }
  // Сырой ответ любого эндпоинта (для дашборда «все параметры»).
  async raw(path, params = {}) { const j = await this._req('GET', path, { auth: true, params }); return j; }
}

// Ранг игрока → bracket живой статистики.
export function rankBracket(rankLevel) {
  const r = +rankLevel || 0;
  if (r >= 9) return 'glory';
  if (r >= 8) return 'honor';
  if (r >= 7) return 'mythic';
  if (r >= 6) return 'legend';
  if (r >= 5) return 'epic';
  return 'all';
}
