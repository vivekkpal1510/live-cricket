import assert from 'node:assert/strict'
import { setTimeout as wait } from 'node:timers/promises'
import { readFileSync } from 'node:fs'
import Ajv from 'ajv'
import formats from 'ajv-formats'
import SwaggerParser from '@apidevtools/swagger-parser'

const base = process.env.BASE_URL
const path = '/matches/demo'
const api = await SwaggerParser.dereference(JSON.parse(readFileSync(new URL('../contracts/openapi.json',import.meta.url))))
const ajv = formats(new Ajv({strict:false}))
const receipt = ajv.compile(api.components.schemas.Receipt)
const ranking = ajv.compile(api.components.schemas.Ranking)
const validPicks=ajv.compile(api.components.schemas.PersonalPicks)
const validAnalysis=ajv.compile(api.components.schemas.Analysis)
const validSockets=ajv.compile(api.components.schemas.SocketSamples)
const frames = ajv.compile(api.components.schemas.Frame)

async function request(route,token,body,method='POST') {
  const headers = {'Content-Type':'application/json'}
  if (token) headers.Authorization = 'Bearer '+token
  const res = await fetch(base+'/api'+route,{method,headers,body:JSON.stringify(body)})
  const data = await res.json()
  if (res.status !== 200) assert.ok(data.error?.code,route)
  return {status:res.status,data}
}
const get = async route => (await request(route,null,undefined,'GET')).data
const snapshot = async () => (await get('/matches')).matches[0]
const board = async () => {
  const data = await get(path+'/leaderboard')
  assert.ok(ranking(data),ajv.errorsText(ranking.errors))
  return data
}
async function login(email,password) {
  const res = await request('/auth/login',null,{email,password})
  assert.equal(res.status,200)
  return res.data
}
const fan = await login('fan@example.test',process.env.FAN_PASSWORD)
const admin = await login(process.env.ADMIN_EMAIL,process.env.ADMIN_PASSWORD)
const predict = (user,body) => request(path+'/predictions',user?.token,body)
const advance = async () => {
  const result = await request(path+'/simulate',admin.token)
  assert.equal(result.status,200)
  return result.data.ball
}
const start = await snapshot()
const socket = new WebSocket(base.replace(/^http/,'ws')+'/ws?matchId=demo&since='+start.lastSeq)
const reports = []
socket.onmessage = event => {
  const frame = JSON.parse(event.data)
  if (frame.type==='leaderboard') {
    assert.ok(frames(frame),ajv.errorsText(frames.errors))
    reports.push(frame)
  }
}
async function checkPush(expected) {
  const deadline = Date.now()+5000
  while (reports.at(-1)?.gameId !== expected.gameId || !reports.length) {
    assert.ok(Date.now()<deadline,'Missing leaderboard push')
    await wait(10)
  }
  assert.deepEqual(reports.at(-1),{type:'leaderboard',matchId:'demo',...expected})
}
try {
  await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject})
  const mine = token=>request(path+'/predictions/mine',token,undefined,'GET')
  const metrics = token=>request('/admin/sockets',token,undefined,'GET')
  assert.equal((await mine()).status,401)
  assert.equal((await metrics()).status,401)
  assert.equal((await metrics(fan.token)).status,403)
  const adminSamples=await metrics(admin.token)
  assert.equal(adminSamples.status,200)
  assert.ok(validSockets(adminSamples.data),ajv.errorsText(validSockets.errors))
  const window = start.nextPrediction
  assert.ok(window && start.innings===1)
  const body = {...window,bucket:'6–10'}
  assert.equal((await predict(null,body)).status,401)
  assert.equal((await request('/matches/unknown/predictions',fan.token,body)).status,404)
  assert.equal((await request('/matches/unknown/leaderboard',null,undefined,'GET')).status,404)
  for (const bad of [{bucket:'6—10'},{userId:'injected'},{gameId:2},{over:2.5},{innings:'1'}])
    assert.equal((await predict(fan,{...body,...bad})).status,400)
  assert.equal((await predict(fan,{...body,innings:2})).status,409)
  assert.equal((await predict(fan,{...body,over:20})).status,409)
  const race = await Promise.all([predict(fan,body),predict(fan,body)])
  assert.deepEqual(race.map(r=>r.status).sort(),[200,409])
  const accepted = race.find(r=>r.status===200).data
  assert.ok(receipt(accepted),ajv.errorsText(receipt.errors))
  assert.equal(accepted.prediction.userId,fan.user.id)
  assert.equal(accepted.prediction.gameId,start.gameId)
  assert.equal(accepted.prediction.bucket,'6-10')
  assert.equal((await mine(fan.token)).data.picks[0].status,'pending')
  assert.deepEqual((await mine(admin.token)).data.picks,[])
  assert.equal(accepted.prediction.points,null)
  assert.equal(accepted.prediction.status,'pending')
  assert.equal(race.find(r=>r.status===409).data.error.code,'DUPLICATE_PREDICTION')
  while ((await snapshot()).legalBalls < (window.over-1)*6) await advance()
  assert.deepEqual((await snapshot()).nextPrediction,window)
  const [other,first] = await Promise.all([predict(admin,{...body,bucket:'0–5'}),advance()])
  assert.equal(first.over,window.over)
  assert.equal(first.ball,1)
  assert.ok([200,409].includes(other.status))
  if (other.status===200) assert.equal(other.data.prediction.bucket,'0-5')
  else assert.equal(other.data.error.code,'OVER_LOCKED')
  assert.equal((await predict(admin,body)).data.error.code,'OVER_LOCKED')
  reports.length=0
  let runs=first.runs+first.extras
  let b=first
  while (b.legalBalls < window.over*6 && b.totalWickets<10) {
    b=await advance()
    runs+=b.runs+b.extras
  }
  const results=await board()
  const expected=results.leaderboard.find(row=>row.userId===fan.user.id)
  assert.equal(expected.points,runs>=6 && runs<=10 ? 10 : 3)
  const personal=(await mine(fan.token)).data
  assert.ok(validPicks(personal),ajv.errorsText(validPicks.errors))
  const pick=personal.picks[0]
  assert.equal(pick.runs,runs)
  assert.equal(pick.points,expected.points)
  const analysis=await get(path+'/analysis')
  assert.ok(validAnalysis(analysis),ajv.errorsText(validAnalysis.errors))
  assert.equal(analysis.lastSeq,b.seq)
  assert.equal(analysis.balls.at(-1).totalRuns,b.totalRuns)
  assert.ok(analysis.trend.every(p=>Math.abs(p.first+p.second+p.tie-100)<0.001))
  assert.equal(results.leaderboard.length,other.status===200?2:1)
  await checkPush(results)
  console.log('Prediction race, lock and settlement passed',{over:window.over,other:other.status,runs,points:expected.points})
  let state = await snapshot()
  for (let i=0;i<320 && state.gameId===start.gameId;i++) {
    await advance()
    state = await snapshot()
  }
  assert.equal(state.gameId,start.gameId+1)
  assert.equal(state.lastSeq > start.lastSeq,true)
  assert.equal((await mine(fan.token)).data.picks[0].points,expected.points)
  assert.deepEqual((await get(path+'/analysis')).balls,[])
  const reset = await board()
  assert.deepEqual(reset,{gameId:state.gameId,leaderboard:[]})
  await checkPush(reset)
  console.log('Game reset and live leaderboard verified',state.gameId)
} finally {socket.close()}
