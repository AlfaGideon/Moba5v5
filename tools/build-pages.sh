#!/usr/bin/env bash
# Собирает статический сайт COACH для GitHub Pages в ./_site
# Пути переписываются в относительные, чтобы сайт работал под /<repo>/ (project pages).
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=_site  # сборка для GitHub Pages
rm -rf "$OUT" && mkdir -p "$OUT"
cp -r demo/. "$OUT/"
cp -r core data uikit "$OUT/"

# index.html: абсолютные /x → ./x
sed -i -E 's#(href|src)="/#\1="./#g' "$OUT/index.html"
# demo/js/app.js: импорты ядра из /core/ → ../core/ (файл лежит в js/)
sed -i -E "s#from '/core/#from '../core/#g" "$OUT/js/app.js"
# ядро: снапшот по пути относительно самого модуля
for f in "$OUT"/core/*.js; do
  # fetch('/core/x.json') → fetch(new URL('./x.json', import.meta.url)); fetch('/data/x') → '../data/x'
  sed -i -E "s#fetch\('/core/([^']+)'\)#fetch(new URL('./\1', import.meta.url))#g; s#fetch\('/data/([^']+)'\)#fetch(new URL('../data/\1', import.meta.url))#g" "$f"
done
touch "$OUT/.nojekyll"

# Проверка: в сайте не осталось абсолютных путей
if grep -rnE '(href|src)="/[^/]|from '\''/|fetch\('\''/' "$OUT" --include='*.html' --include='*.js' ; then
  echo "ERROR: absolute paths remain" >&2; exit 1
fi
echo "Site built: $(find "$OUT" -type f | wc -l) files, $(du -sh "$OUT" | cut -f1)"
