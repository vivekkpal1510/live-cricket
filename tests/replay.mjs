import assert from 'node:assert/strict'
import { randomBytes } from 'node:crypto'
import http from 'node:http'
import https from 'node:https'
import { setTimeout as wait } from 'node:timers/promises'
import { readFileSync } from 'node:fs'
import Ajv from 'ajv'
import formats from 'ajv-formats'

const base = process.env.BASE_URL ?? 'http://localhost:3000'
const endpoint = base.replace(/^http/,'ws')+'/ws?matchId=demo&since='
const valid = formats(new Ajv({strict:false})).compile(
  JSON.parse(readFileSync(new URL('../contracts/events.schema.json',import.meta.url))))
const start = new Date().toISOString()

async function invalid(query,status) {
  const client = base.startsWith('https:') ? https : http
  const result = await new Promise((resolve,reject)=>{
    const request = client.get(base+'/ws?'+query,{headers:{
      Connection:'Upgrade',Upgrade:'websocket',Origin:base,
      'Sec-WebSocket-Version':'13','Sec-WebSocket-Key':randomBytes(16).toString('base64')
    }},response=>{
      let body = ''
      response.on('data',part=>body+=part)
      response.on('end',()=>resolve({code:response.statusCode,body}))
    })
    request.on('error',reject)
    request.on('upgrade',(_,socket)=>{socket.destroy();reject(Error('Invalid upgrade accepted'))})
  })
  assert.equal(result.code,status,query)
  assert.ok(JSON.parse(result.body).error.code)
}
for (const query of ['matchId=demo','since=0','matchId=demo&since=-1','matchId=demo&since=1.5',
  'matchId=demo&since=0&since=0','matchId=demo&since=99999999999']) await invalid(query,400)
await invalid('matchId=unknown&since=0',404)

async function latest() {
  return (await (await fetch(base+'/api/matches')).json()).matches[0].lastSeq
}

async function until(condition) {
  const deadline = Date.now()+25000
  while (!await condition()) {
    assert.ok(Date.now()<deadline,'Replay timed out')
    await wait(25)
  }
}

const fans = Array.from({length:5},()=>({rows:[],updates:[],times:[],messages:[]}))
const withChat = process.argv.includes('--chat')
async function chat(text) {
  const response=await fetch(base+'/api/auth/login',{method:'POST',
    headers:{'Content-Type':'application/json'},
    body:JSON.stringify({email:'fan@example.test',password:process.env.FAN_PASSWORD})})
  assert.equal(response.status,200)
  const {token}=await response.json()
  const sent=await fetch(base+'/api/matches/demo/chat',{method:'POST',
    headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},body:JSON.stringify({text})})
  assert.equal(sent.status,200)
  return (await sent.json()).message
}
function join(fan,since) {
  const socket = new WebSocket(endpoint+since)
  fan.socket = socket
  socket.onerror = ()=>{throw Error('WebSocket error')}
  socket.onmessage = ({data})=>{
    const received = Date.now()
    const frame = JSON.parse(data)
    assert.ok(valid(frame),valid.errorsText)
    if (frame.type === 'chat') fan.messages.push(frame.message)
    if (frame.type === 'match_updated') {
      assert.equal(frame.lastSeq,fan.rows.at(-1)?.seq)
      fan.updates.push(frame.lastSeq)
    } else if (frame.type === 'ball') {
      assert.equal(frame.seq,(fan.rows.at(-1)?.seq ?? since)+1)
      fan.rows.push(frame)
      fan.times.push(received)
    }
  }
}

try {
  const from = await latest()
  fans.forEach(f=>join(f,from))
  await until(()=>fans.every(f=>f.rows.length>=1))
  fans.forEach(f=>f.socket.close())
  await until(()=>fans.every(f=>f.socket.readyState === WebSocket.CLOSED))
  const cutoff = Math.max(...fans.map(f=>f.rows.at(-1).seq))
  const missed = withChat ? await chat('While disconnected') : undefined
  await until(async()=>await latest() >= cutoff+5)
  const watermark = await latest()
  const connected = Date.now()
  fans.forEach(f=>join(f,f.rows.at(-1).seq))
  if (withChat) {
    await until(()=>fans.every(f=>f.socket.readyState===WebSocket.OPEN))
    const recent = await (await fetch(base+'/api/matches/demo/chat?limit=1')).json()
    assert.deepEqual(recent.messages,[missed])
    const live = await chat('delayed')
    await until(()=>fans.every(f=>f.messages.length>0))
    for (const fan of fans) assert.deepEqual(fan.messages,[live])
  }
  await until(()=>fans.every(f=>f.rows.at(-1).seq>=watermark+2))
  const res = await fetch(base+'/api/matches/demo/balls?since='+from)
  const {balls} = await res.json()
  for (const f of fans) {
    f.rows.forEach((row,i)=>{
      const {commentary,...facts} = balls[i]
      // Replay may include a completed line. Live commentary arrives separately.
      assert.deepEqual(row,row.commentary===undefined ? facts : balls[i])
    })
    assert.ok(f.updates.length>0)
  }
  console.log(JSON.stringify({start,withChat,finish:new Date().toISOString(),fans:fans.length,cutoff,
    watermark,through:watermark+2,replayMs:fans.map(f=>f.times[watermark-from-1]-connected)}))
} finally {
  fans.forEach(f=>f.socket?.close())
}
