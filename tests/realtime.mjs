import { randomUUID } from 'node:crypto'
import assert from 'node:assert/strict'
import { writeFileSync } from 'node:fs'
import { parseArgs } from 'node:util'
import { setTimeout as wait } from 'node:timers/promises'

const {values} = parseArgs({options:{
  clients:{type:'string',default:'50'}, balls:{type:'string',default:'100'},
  output:{type:'string'}, chat:{type:'boolean'}, commentary:{type:'boolean'}
}})
const clients = Number(values.clients), count = Number(values.balls)
assert.ok(Number.isSafeInteger(clients) && clients > 0 && Number.isSafeInteger(count) && count > 0)
const origin = process.env.BASE_URL || 'http://localhost:3000'
const url = origin.replace(/^http/,'ws') + '/ws?matchId=demo&since='
const start = new Date().toISOString()
const approved = []
async function exerciseChat() {
  assert.ok(['localhost','127.0.0.1'].includes(new URL(origin).hostname))
  const signup = await fetch(origin+'/api/auth/signup',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({name:'Test fan',email:randomUUID()+'@example.test',password:randomUUID()})})
  assert.equal(signup.status,200)
  const {token} = await signup.json()
  for (const text of ['Good shot!', 'abusive', 'delayed', 'outage', 'Great over!']) {
    const res = await fetch(origin+'/api/matches/demo/chat',{method:'POST',
      headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},body:JSON.stringify({text})})
    assert.equal(res.status,text==='abusive' ? 422 : text==='outage' ? 503 : 200)
    if (res.ok) approved.push((await res.json()).message)
  }
}
const samples = []
const fans = []
const errors = []
let finished = false

async function snapshot() {
  const before = Date.now()
  const res = await fetch(origin+'/api/matches',{signal:AbortSignal.timeout(5000)})
  const after = Date.now()
  assert.ok(res.ok && res.headers.has('x-server-time-ms'))
  const server = Number(res.headers.get('x-server-time-ms'))
  samples.push({before,after,offset:server-(before+after)/2,rtt:after-before})
  return (await res.json()).matches[0].lastSeq
}

async function calibrate() {
  const from = samples.length
  for (let i=0;i<7;i++) await snapshot()
  return samples.slice(from).sort((a,b)=>a.rtt-b.rtt)[0]
}

async function until(ready,timeout) {
  const deadline = Date.now()+timeout
  while (!ready()) {
    if (errors.length || Date.now() > deadline) {
      throw Error(JSON.stringify({errors, received:fans.map(f=>f.rows.length)}))
    }
    await wait(30)
  }
}

try {
  const since = await snapshot()
  for (let id=1;id<=clients;id++) {
    const socket = new WebSocket(url+since)
    const fan = {id,socket,rows:[],cursor:since,rankings:[],messages:[],lines:new Map()}
    fans.push(fan)
    socket.onmessage = ({data}) => {
      const received = Date.now()
      const b = JSON.parse(data)
      if (b.type === 'commentary') {
        if (b.ballSeq>fan.cursor || fan.lines.has(b.ballSeq)) errors.push({id,invalidLine:b.ballSeq})
        fan.lines.set(b.ballSeq,b)
      }
      if (b.type === 'chat') fan.messages.push(b.message)
      if (b.type === 'leaderboard') fan.rankings.push(b)
      if (b.type !== 'ball') return
      if (fan.cursor+1 !== b.seq) errors.push({id,previous:fan.cursor,seq:b.seq})
      fan.cursor = b.seq
      fan.rows.push({received,ball:b})
    }
    socket.onerror = () => errors.push({id,error:'socket error'})
    socket.onclose = e => { if (!finished) errors.push({id,close:e.code}) }
  }
  await until(()=>fans.every(f=>f.socket.readyState === WebSocket.OPEN),15000)
  const initial = await calibrate()
  const cutoff = await snapshot()
  await until(()=>fans.every(f=>f.cursor >= cutoff),10000)
  // Exclude handshake and catch-up, then measure the next full window.
  const from = Math.max(...fans.map(f=>f.cursor))
  const through = from+count
  console.log({start,origin,clients,from,through,initial})
  if (values.chat) await exerciseChat()
  await until(()=>fans.every(f=>f.cursor >= through),count*3500+15000)
  const measuredLines = fan=>[...fan.lines.keys()].filter(n=>n>from && n<=through).length
  if (values.commentary) await until(()=>fans.every(f=>measuredLines(f)===count),18000)
  const final = await calibrate()
  const res = await fetch(origin+'/api/matches/demo/balls?since='+from)
  assert.ok(res.ok)
  const history = (await res.json()).balls.slice(0,count)
  const offset = (initial.offset+final.offset)/2
  const uncertainty = Math.max(initial.rtt,final.rtt)/2 + Math.abs(initial.offset-final.offset)/2 + 1
  const timings = fans.map(f=>f.rows.filter(row=>row.ball.seq > from && row.ball.seq <= through))
  const latencies = timings.flatMap(rows=>rows.map(r=>r.received+offset-Date.parse(r.ball.occurredAt))).sort((a,b)=>a-b)
  const percentile = p=>latencies[Math.ceil(p*latencies.length)-1]
  const gaps = history.slice(1).map((b,i)=>Date.parse(b.occurredAt)-Date.parse(history[i].occurredAt))
  const boards = fans.map(f=>f.rankings.length)
  const summary = {commentaryPairs:fans.reduce((n,f)=>n+measuredLines(f),0),chatPairs:fans.reduce((n,f)=>n+f.messages.length,0),minBoards:Math.min(...boards),maxBoards:Math.max(...boards),start,finish:new Date().toISOString(),origin,clients,from,through,pairs:latencies.length,
    offset,uncertainty,min:latencies[0],p50:percentile(.50),p95:percentile(.95),p99:percentile(.99),
    max:latencies.at(-1),maxGap:Math.max(0,...gaps),errors}
  console.log(JSON.stringify(summary))
  if (values.output) writeFileSync(values.output, JSON.stringify({summary,samples,
    occurredAt:history.map(b=>b.occurredAt),received:timings.map(rows=>rows.map(r=>r.received))},null,1))
  assert.deepEqual(errors,[])
  if (values.chat) {
    assert.equal(approved.length,3)
    for (const fan of fans) assert.deepEqual(fan.messages,approved)
  }
  if (count >= 30) {
    assert.ok(summary.minBoards > 0)
    const res = await fetch(origin+'/api/matches/demo/leaderboard')
    const ranking = await res.json()
    for (const fan of fans) {
      assert.deepEqual(fan.rankings.at(-1),{type:'leaderboard',matchId:'demo',...ranking})
    }
  }
  assert.equal(history.length,count)
  assert.equal(summary.pairs,clients*count)
  history.forEach((ball,i)=>assert.equal(ball.seq,from+i+1))
  for (const [i,rows] of timings.entries()) {
    for (const [j,{ball}] of rows.entries()) {
      const {commentary,...facts} = history[j]
      assert.deepEqual(ball,facts)
      if (values.commentary) {
        assert.ok(commentary && !commentary.includes('999'))
        assert.deepEqual(fans[i].lines.get(ball.seq),{type:'commentary',matchId:ball.matchId,
          gameId:ball.gameId,ballSeq:ball.seq,text:commentary})
      }
    }
  }
  assert.ok(summary.max + uncertainty <= 1000 && summary.min >= -uncertainty)
  assert.ok(summary.maxGap <= 3000)
  console.log('All live deliveries verified against REST')
} finally {
  finished = true
  for (const f of fans) f.socket.close()
}
