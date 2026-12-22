#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export LLM_SAVE_QUOTA=false
export COMPOSE_PROJECT_NAME="cricket-ai-test-$$"
export COMPOSE_FILE=compose.yaml:tests/provider.yaml
export JWT_SECRET="$(openssl rand -hex 32)"
export FAN_PASSWORD="$(openssl rand -hex 16)"
export ADMIN_EMAIL="admin@example.test"
export ADMIN_PASSWORD="$(openssl rand -hex 20)"
export SIM_INTERVAL_MS=600000
export WEB_PORT="${TEST_PORT:-13003}"
export MONGODB_URI='mongodb://mongo:27017/cricket_test?replicaSet=rs0'
export BASE_URL="http://127.0.0.1:$WEB_PORT"
export LLM_BASE_URL='' LLM_API_KEY='' LLM_MODEL=''
trap 'docker compose down -v --remove-orphans' EXIT
docker compose up --build -d --wait --wait-timeout 180
node tests/auth.mjs signup
node tests/ai.mjs
docker compose exec -T mongo mongosh cricket_test --quiet --eval '
  assert(db.balls.findOne({seq:2}).attempts === 1)
  assert(db.balls.countDocuments({commentaryStatus:"done"})===3)
  db.saved.insertMany(db.balls.find().toArray())
'
docker compose stop mock-provider
node tests/ai.mjs outage
docker compose stop backend
docker compose exec -T mongo mongosh cricket_test --quiet --eval '
  assert(db.balls.findOne({seq:4}).commentaryStatus==="pending")
'
docker compose start --wait mock-provider backend
node tests/ai.mjs restart
docker compose exec -T mongo mongosh cricket_test --quiet --eval '
  assert(db.balls.countDocuments({commentaryStatus:"done"})===4)
  db.saved.find().forEach(b=>assert(EJSON.stringify(b)===EJSON.stringify(db.balls.findOne({_id:b._id}))))
'
