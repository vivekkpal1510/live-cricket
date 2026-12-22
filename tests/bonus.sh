#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export COMPOSE_PROJECT_NAME="cricket-bonus-test-$$"
export COMPOSE_FILE=compose.yaml:compose.bonus.yaml:tests/provider.yaml:tests/bonus.yaml
export JWT_SECRET="$(openssl rand -hex 32)"
export ADMIN_EMAIL=admin@example.test ADMIN_PASSWORD="$(openssl rand -hex 20)"
export SIM_INTERVAL_MS=600000 WEB_PORT=13015
export MONGODB_URI='mongodb://mongo:27017/cricket_test?replicaSet=rs0'
export LLM_BASE_URL='' LLM_API_KEY='' LLM_MODEL=''
trap 'docker compose down -v --remove-orphans' EXIT
docker compose up --build -d --wait --wait-timeout 180
docker compose exec -T redis redis-cli --raw pubsub numsub cricket:demo:events | grep -x 2
node tests/bonus.mjs
docker compose restart backend hub
docker compose up -d --wait --wait-timeout 120
node tests/bonus.mjs restart
docker compose exec -T mongo mongosh cricket_test --quiet --eval '
  assert(db.inningsSummaries.countDocuments({gameId:1})===2)
  assert(db.inningsSummaries.countDocuments({gameId:1,attempts:{$gte:1},"summary.highlights":{$size:3}})===2)
  assert(db.balls.countDocuments()===db.matches.findOne({_id:"demo"}).lastSeq.toNumber())
  print("Unique summaries, invalid response retry and contiguous storage verified")
'
