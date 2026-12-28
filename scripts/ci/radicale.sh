#!/usr/bin/env bash
# Démarre un serveur Radicale jetable (CalDAV et CardDAV) avec un compte de test.
set -euo pipefail
VERSION="${RADICALE_VERSION:-3.9.4}"
PORT="${RADICALE_PORT:-5232}"
DIR="$(mktemp -d)"

python3 -m venv "$DIR/venv"
"$DIR/venv/bin/pip" install -q "radicale==$VERSION"
echo "test-android:ci-radicale-jetable" > "$DIR/users"
nohup "$DIR/venv/bin/python" -m radicale --config "" --hosts "127.0.0.1:$PORT" \
  --auth-type htpasswd --auth-htpasswd-filename "$DIR/users" --auth-htpasswd-encryption plain \
  --storage-filesystem-folder "$DIR/collections" > "$DIR/radicale.log" 2>&1 &
for i in $(seq 30); do
  if curl -sS -o /dev/null "http://localhost:$PORT/" 2>/dev/null; then exit 0; fi
  sleep 1
done
cat "$DIR/radicale.log"; exit 1
