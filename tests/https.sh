#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export LLM_SAVE_QUOTA=false
export COMPOSE_PROJECT_NAME="cricket-https-test-$$"
export COMPOSE_FILE=compose.yaml:compose.https.yaml:tests/provider.yaml
report=docs/realtime-step8.json
if [ "${1:-}" = "--bonus" ]; then
  export COMPOSE_FILE=compose.yaml:compose.https.yaml:compose.bonus.yaml:tests/provider.yaml
  report=docs/realtime-bonus.json
fi
export JWT_SECRET="$(openssl rand -hex 32)"
export ADMIN_EMAIL=admin@example.test ADMIN_PASSWORD="$(openssl rand -hex 20)"
export HTTPS_BIND=127.0.0.1 HTTPS_PORT="${TEST_TLS_PORT:-13443}" SIM_INTERVAL_MS=2500
export MONGODB_URI='mongodb://mongo:27017/cricket_test?replicaSet=rs0'
export BASE_URL="https://127.0.0.1:$HTTPS_PORT"
TLS_DIR=$(mktemp -d /private/tmp/cricket-tls.XXXXXXXX 2>/dev/null || mktemp -d)
export TLS_DIR
cleanup() {
  docker compose down -v --remove-orphans
  rm -f "$TLS_DIR/privkey.pem" "$TLS_DIR/fullchain.pem"
  rmdir "$TLS_DIR"
}
trap cleanup EXIT
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=localhost' \
  -addext 'subjectAltName=IP:127.0.0.1,DNS:localhost' \
  -keyout "$TLS_DIR/privkey.pem" -out "$TLS_DIR/fullchain.pem"
export NODE_EXTRA_CA_CERTS="$TLS_DIR/fullchain.pem"
docker compose up --build -d --wait --wait-timeout 180
curl --cacert "$NODE_EXTRA_CA_CERTS" --retry 5 --retry-connrefused -fsS "$BASE_URL/api/health"
node tests/realtime.mjs --clients "${TEST_CLIENTS:-50}" --balls 100 --chat --commentary --output "${TEST_REPORT:-$report}"
node tests/replay.mjs
node tests/origin.mjs
