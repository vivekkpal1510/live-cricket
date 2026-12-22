#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export LLM_SAVE_QUOTA=false
export COMPOSE_PROJECT_NAME="cricket-browser-test-$$"
export COMPOSE_FILE=compose.yaml:tests/provider.yaml
export JWT_SECRET="$(openssl rand -hex 32)"
export FAN_PASSWORD="$(openssl rand -hex 16)"
export ADMIN_EMAIL="admin@example.test"
export ADMIN_PASSWORD="$(openssl rand -hex 20)"
export SIM_INTERVAL_MS=2500
export WEB_PORT="${TEST_PORT:-13004}"
export MONGODB_URI='mongodb://mongo:27017/cricket_test?replicaSet=rs0'
export BASE_URL="http://127.0.0.1:$WEB_PORT"
export LLM_BASE_URL='' LLM_API_KEY='' LLM_MODEL=''
trap 'docker compose down -v --remove-orphans' EXIT
docker compose up --build -d --wait --wait-timeout 180
node tests/browser.mjs
