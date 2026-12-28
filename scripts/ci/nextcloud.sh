#!/usr/bin/env bash
# Démarre un Nextcloud jetable avec deux comptes de test et attend qu'il réponde.
# Mots de passe propres à ce conteneur temporaire, sans valeur ailleurs.
set -euo pipefail
IMAGE="${NEXTCLOUD_IMAGE:-nextcloud:35-apache}"
PORT="${NEXTCLOUD_PORT:-8080}"

docker run -d --name myown-nextcloud -p "127.0.0.1:$PORT:80" \
  -e SQLITE_DATABASE=nextcloud \
  -e NEXTCLOUD_ADMIN_USER=admin -e NEXTCLOUD_ADMIN_PASSWORD=ci-admin-jetable \
  -e NEXTCLOUD_TRUSTED_DOMAINS="localhost 127.0.0.1" "$IMAGE" >/dev/null

occ() { docker exec -u www-data "$@"; }
for i in $(seq 60); do
  if curl -fsS "http://localhost:$PORT/status.php" 2>/dev/null | grep -q '"installed":true'; then break; fi
  if [ "$i" = 60 ]; then docker logs --tail 50 myown-nextcloud; exit 1; fi
  sleep 2
done
for user in test-android test-android2; do
  occ -e OC_PASS="ci-$user-jetable" myown-nextcloud php occ user:add --password-from-env "$user"
done
# Les tests créent plusieurs agendas d'affilée ; Nextcloud limite sinon leur nombre par heure.
occ myown-nextcloud php occ config:app:set dav rateLimitCalendarCreation --value=1000
