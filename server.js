// Статический сервер демо COACH. Запуск: node server.js  (порт 3000, 0.0.0.0)
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, join, normalize } from 'node:path';

const ROOT = process.cwd();
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.json': 'application/json; charset=utf-8', '.webp': 'image/webp', '.png': 'image/png', '.svg': 'image/svg+xml', '.ico': 'image/x-icon' };

function route(url) {
  let p = decodeURIComponent(url.split('?')[0]);
  if (p === '/' || p === '/index.html') return join(ROOT, 'demo/index.html');
  if (p.startsWith('/core/')) return join(ROOT, p);
  if (p.startsWith('/data/')) return join(ROOT, p);
  if (p.startsWith('/uikit/')) return join(ROOT, p);
  if (p.startsWith('/assets/')) return join(ROOT, 'demo', p);
  if (p.startsWith('/css/')) return join(ROOT, 'demo', p);
  if (p.startsWith('/js/')) return join(ROOT, 'demo', p);
  return join(ROOT, 'demo', p);
}

createServer(async (req, res) => {
  try {
    const path = normalize(route(req.url)).replace(/^(\.\.[/\\])+/, '');
    if (!path.startsWith(ROOT)) { res.writeHead(403); return res.end('forbidden'); }
    const body = await readFile(path);
    res.writeHead(200, { 'Content-Type': MIME[extname(path)] || 'application/octet-stream', 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'no-cache' });
    res.end(body);
  } catch {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('not found');
  }
}).listen(3000, '0.0.0.0', () => console.log('COACH demo on http://0.0.0.0:3000'));
