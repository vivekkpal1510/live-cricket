#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export LLM_SAVE_QUOTA=false
export COMPOSE_PROJECT_NAME="cricket-prediction-test-$$"
# Never send test deliveries to a configured live provider.
export LLM_BASE_URL='' LLM_API_KEY='' LLM_MODEL=''
export JWT_SECRET="$(openssl rand -hex 32)"
export FAN_PASSWORD="$(openssl rand -hex 16)"
export ADMIN_EMAIL="admin@example.test"
export ADMIN_PASSWORD="$(openssl rand -hex 20)"
# Keep the first over open while the test controls deliveries via the real admin route.
export SIM_INTERVAL_MS=600000
export WEB_PORT="${TEST_PORT:-13001}"
export MONGODB_URI='mongodb://mongo:27017/cricket_test?replicaSet=rs0'
export BASE_URL="http://127.0.0.1:$WEB_PORT"
trap 'docker compose down -v' EXIT
docker compose up --build -d --wait --wait-timeout 180
query() {
  docker compose exec -T mongo mongosh cricket_test --quiet --eval "$1"
}
node tests/auth.mjs signup
node tests/predictions.mjs
docker compose stop backend
query '
  const p = db.predictions.findOne({gameId:1,status:"scored"})
  assert(p)
  assert(db.predictions.getIndexes().some(i=>i.unique && i.key.matchId && i.key.gameId && i.key.innings && i.key.over && i.key.userId))
  db.original.insertOne(p)
  db.overs.updateOne({gameId:1,innings:1,over:1},{$set:{settlementStatus:"pending"}})
  // An interrupted prior game with a closed partial over and a never-started next over.
  db.overs.insertOne({_id:"demo:0:2:3",matchId:"demo",gameId:Long(0),innings:2,over:3,runs:5,closed:true,settlementStatus:"pending"})
  for (const over of [3,4]) db.predictions.insertOne({...p,_id:"fixture"+over,gameId:Long(0),innings:2,over,status:"pending",points:null,bucket:"0-5"})
'
docker compose start --wait backend
query '
  const original=db.original.findOne()
  const retry=db.predictions.findOne({_id:original._id})
  assert(retry.status==="scored" && retry.points===original.points)
  assert(db.predictions.countDocuments({userId:original.userId,gameId:1})===1)
  assert(db.predictions.findOne({_id:"fixture3"}).points===10)
  assert(db.predictions.findOne({_id:"fixture4"}).status==="void")
  assert(db.overs.countDocuments({closed:true,settlementStatus:"pending"})===0)
'
echo 'Settlement retry, partial over and void checks passed'
