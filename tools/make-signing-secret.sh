#!/usr/bin/env bash
# Создаёт ключ подписи COACH и готовит ОДИН секрет COACH_KEYSTORE_BASE64 для GitHub.
# Пароль вводится скрыто; в командной строке и в истории shell он не появляется.
# Требуется: keytool (JDK 17+ или Android Studio), python3, base64.
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -e coach-release.jks ] || [ -e coach-secret.json ]; then
  echo "Файлы coach-release.jks или coach-secret.json уже есть. Удали их, если хочешь создать новый ключ."
  echo "ВНИМАНИЕ: новый ключ нельзя будет использовать для обновления уже установленных APK."
  exit 1
fi

read -r -s -p "Придумай пароль для ключа (минимум 8 символов): " PW; echo
read -r -s -p "Повтори пароль: " PW2; echo
[ "$PW" = "$PW2" ] || { echo "Пароли не совпадают."; exit 1; }
[ "${#PW}" -ge 8 ] || { echo "Пароль короче 8 символов."; exit 1; }

export COACH_PW="$PW"
keytool -genkeypair -v -keystore coach-release.jks -alias coach -keyalg RSA -keysize 2048 \
  -validity 10000 -storepass:env COACH_PW -keypass:env COACH_PW -dname "CN=COACH, O=Moba5v5"

python3 - <<'PY'
import base64, json, os
data = open("coach-release.jks", "rb").read()
secret = {"password": os.environ["COACH_PW"], "alias": "coach",
          "keystore": base64.b64encode(data).decode("ascii")}
with open("coach-secret.json", "w", encoding="utf-8") as f:
    json.dump(secret, f, ensure_ascii=False)
PY
unset COACH_PW PW PW2

cat <<'MSG'

Готово. Созданы два файла в корне репозитория (оба в .gitignore, в git не попадут):
  coach-release.jks  — ключ подписи (сохрани его в надёжном месте, без него OTA не работает)
  coach-secret.json  — содержимое ОДНОГО секрета

Дальше:
  1. Открой coach-secret.json, скопируй ВСЁ содержимое (одна строка).
  2. GitHub → Settings → Secrets and variables → Actions → COACH_KEYSTORE_BASE64 → Update.
  3. Вставь скопированное в поле Secret и нажми Update secret.
  4. Удали coach-secret.json (он содержит пароль): rm coach-secret.json
MSG
