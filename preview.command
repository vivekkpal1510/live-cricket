#!/bin/sh
# Run a temporary preview without needing production credentials or modifying the regular volume.
set -eu
cd "$(dirname "$0")"
export COMPOSE_PROJECT_NAME="cricket-preview-$$"
export JWT_SECRET="$(openssl rand -hex 32)"
export ADMIN_EMAIL=admin@example.test
export ADMIN_PASSWORD="$(openssl rand -hex 20)"
export WEB_PORT="${PREVIEW_PORT:-3000}"
export SIM_INTERVAL_MS=2500
export MONGODB_URI='mongodb://mongo:27017/cricket_preview?replicaSet=rs0'
trap 'docker compose down -v' EXIT
trap 'exit 0' INT TERM HUP
docker compose up --build -d --wait --wait-timeout 180
url="http://127.0.0.1:$WEB_PORT"
curl -fsS --retry 5 --retry-connrefused "$url/api/health" >/dev/null
printf '\nLive Cricket is ready at %s\n' "$url"
printf 'Use a test account. Press Return to stop and delete this temporary preview and its data.\n'
read -r ignored || true
