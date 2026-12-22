#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export LLM_SAVE_QUOTA=false
export COMPOSE_PROJECT_NAME="cricket-test-$$"
# Never send test deliveries to a configured live provider.
export LLM_BASE_URL='' LLM_API_KEY='' LLM_MODEL=''
export JWT_SECRET="$(openssl rand -hex 32)"
export FAN_PASSWORD="$(openssl rand -hex 16)"
export ADMIN_EMAIL="admin@example.test"
export ADMIN_PASSWORD="$(openssl rand -hex 20)"
export SIM_INTERVAL_MS=2500
export WEB_PORT="${TEST_PORT:-13000}"
export MONGODB_URI='mongodb://mongo:27017/cricket_test?replicaSet=rs0'
url="http://127.0.0.1:$WEB_PORT"
trap 'docker compose down -v' EXIT
docker compose up --build -d --wait --wait-timeout 180
check_proxy() {
  curl --retry 5 --retry-connrefused -fsS "$url/" | grep -q '<title>Live Cricket</title>'
  test "$(curl -fsS "$url/api/health")" = '{"status":"ok"}'
}
check_proxy
query() {
  docker compose exec -T mongo mongosh cricket_test --quiet --eval "$1"
}
before=$(BASE_URL="$url" node tests/live.mjs)
BASE_URL="$url" node tests/auth.mjs signup
query 'db.probe.insertOne({_id:"persistent"})'
docker compose up -d --force-recreate --wait --wait-timeout 180
query 'quit(db.probe.countDocuments({_id:"persistent"}) === 1 ? 0 : 1)'
check_proxy
BASE_URL="$url" node tests/live.mjs "$before"
BASE_URL="$url" node tests/auth.mjs login
BASE_URL="$url" node tests/replay.mjs
docker compose stop backend
query '
  assert(db.users.getIndexes().some(i => i.unique && i.key.email))
  assert(db.users.countDocuments({}) === 3)
  assert(db.users.countDocuments({email:"race@example.test"}) === 1)
  assert(db.users.countDocuments({role:"admin"}) === 1)
  db.users.find().forEach(user => {
    assert(!("password" in user))
    assert(user.passwordHash.startsWith("$2") && user.passwordHash.length === 60)
    assert(user.createdAt instanceof Date)
  })
  const state = db.matches.findOne({_id:"demo"})
  assert(state.lastSeq.toNumber() === db.balls.countDocuments({commentaryStatus:"pending"}))
  assert(db.balls.getIndexes().some(i => i.unique && i.key.matchId && i.key.seq))
  assert(db.overs.getIndexes().some(i => i.unique && i.key.matchId && i.key.gameId && i.key.innings && i.key.over))
  assert(db.overs.countDocuments({closed:true}) > 0)
  assert(db.overs.countDocuments({closed:true, settlementStatus:{$ne:"settled"}}) === 0)
  db.overs.find().forEach(o => {
    const rows = db.balls.find({matchId:o.matchId,gameId:o.gameId,innings:o.innings,over:o.over}).toArray()
    assert(o.runs === rows.reduce((sum, b) => sum + b.runs + b.extras, 0))
  })
'
echo 'Startup, proxy and persistence passed'
