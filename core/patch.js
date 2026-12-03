// core/patch.js — РЕАКЦИЯ НА ПАТЧИ. Два независимых механизма:
//  1) Детектор по трендам винрейта: баф/нерф виден из реальных данных за дни,
//     без всякого парсинга текста. Это основной, надёжный путь.
//  2) Парсер патчноутов: мгновенная реакция в день патча (эвристика + LLM).
// Дельты накладываются на живые статы, пока 7-дневное среднее не догонит.

// ---- 1) Детектор бафов/нерфов по трендам --------------------------------
export function detectTrendShift(trends, window = 7) {
  const pts = (trends || []).filter((t) => typeof t.win === 'number').sort((a, b) => String(a.date).localeCompare(String(b.date)));
  if (pts.length < window + 3) return { delta: 0, signal: 'stable', recent: null, prior: null };
  const recent = pts.slice(-window);
  const prior = pts.slice(-2 * window, -window);
  const avg = (a) => a.reduce((s, x) => s + x.win, 0) / (a.length || 1);
  const r = avg(recent), p = avg(prior);
  const delta = (r - p) * 100; // в процентных пунктах
  const signal = delta > 1.5 ? 'buff' : delta < -1.5 ? 'nerf' : 'stable';
  return { delta, signal, recent: r, prior: p };
}

// Агрегированный сдвиг меты по всем героям (для баннера «что изменилось в патче»).
export async function metaShift(client, catalog, top = 25) {
  const out = [];
  for (const h of catalog.slice(0, top)) {
    try {
      const tr = await client.trends(h.id, '30');
      const s = detectTrendShift(tr);
      if (s.signal !== 'stable') out.push({ hero: h, ...s });
    } catch {}
  }
  return out.sort((a, b) => Math.abs(b.delta) - Math.abs(a.delta));
}

// ---- 2) Парсер патчноутов (эвристика, RU+EN) ----------------------------
const BUFF = /усилен|баф|увеличен|повыш|улучш|buff|increased|improved|enhanced|strengthened|raised/i;
const NERF = /ослаблен|нерф|уменьшен|сниж|пониж|ослаб|nerf|decreased|reduced|weakened|lowered|cut/i;
const REWORK = /реворк|переработан|новый герой|new hero|rework|reworked|revamp/i;

export function parsePatchNotes(text, catalog) {
  const deltas = [];
  const lines = String(text || '').split(/[\n.;]/).map((s) => s.trim()).filter(Boolean);
  for (const line of lines) {
    const dir = BUFF.test(line) && !NERF.test(line) ? 1 : NERF.test(line) && !BUFF.test(line) ? -1 : 0;
    const rework = REWORK.test(line);
    if (!dir && !rework) continue;
    for (const h of catalog) {
      const names = [h.name, h.ru].filter(Boolean);
      if (names.some((n) => new RegExp(`\\b${escapeRe(n)}\\b`, 'i').test(line))) {
        deltas.push({ heroId: h.id, hero: h.ru || h.name, dir, rework, note: line.slice(0, 140) });
        break;
      }
    }
  }
  return deltas;
}
const escapeRe = (s) => String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

// ---- LLM-хук (опционально, ключ пользователя) ---------------------------
// Для надёжного разбора патчноутов и обновления трейтов при реворках.
export async function parseWithLLM(text, catalog, { apiKey, endpoint = 'https://api.openai.com/v1/chat/completions', model = 'gpt-4o-mini' } = {}) {
  if (!apiKey) throw new Error('Нет API-ключа LLM');
  const names = catalog.map((h) => `${h.id}:${h.ru || h.name}`).join(', ');
  const sys = 'Ты парсер патчноутов Mobile Legends. Верни ТОЛЬКО JSON-массив объектов {"heroId":number,"dir":1|-1,"rework":bool,"note":"кратко"}. dir=1 баф, -1 нерф. Имена героев сопоставляй со списком id:имя.';
  const res = await fetch(endpoint, {
    method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${apiKey}` },
    body: JSON.stringify({ model, temperature: 0, messages: [ { role: 'system', content: sys }, { role: 'user', content: `Список героев: ${names}\n\nПатчноут:\n${text}` } ] }),
  });
  const json = await res.json();
  const content = json?.choices?.[0]?.message?.content || '[]';
  try { return JSON.parse(content.replace(/```json|```/g, '').trim()); } catch { return []; }
}

// ---- Наложение дельт на живые статы (мгновенная реакция) ----------------
export function applyDeltas(deltas, stats, step = 0.012) {
  const adjusted = { ...stats };
  const applied = [];
  for (const d of deltas) {
    if (!d.heroId || !d.dir) continue;
    const s = adjusted[d.heroId] || { win: 0.5, pick: 0, ban: 0 };
    adjusted[d.heroId] = { ...s, win: Math.max(0.3, Math.min(0.7, (s.win || 0.5) + d.dir * step)), patchDelta: d.dir };
    applied.push(d);
  }
  return { stats: adjusted, applied };
}
