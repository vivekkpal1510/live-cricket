import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {once} from 'node:events'
import {setTimeout as wait} from 'node:timers/promises'
import {readFileSync} from 'node:fs'
import Ajv from 'ajv'
import formats from 'ajv-formats'
import {chromium} from 'playwright-core'

const valid=formats(new Ajv({strict:false})).compile(JSON.parse(readFileSync('contracts/events.schema.json')))
const base='http://127.0.0.1:13015'
const api=base+'/api/matches/demo'
const state=async()=>{
  const response=await fetch(base+'/api/matches')
  assert.equal(response.status,200,'API must reach the writer through Nginx')
  return (await response.json()).matches[0]
}
const sockets=[]
async function until(done) {
  const end=Date.now()+25000
  while (!done()) {
    assert.ok(Date.now()<end,'Event timeout')
    await wait(40)
  }
}
async function connect(port,since) {
  const ws=new WebSocket('ws://127.0.0.1:'+port+'/ws?matchId=demo&since='+since)
  sockets.push(ws)
  const fan={ws,cursor:since,lines:new Set(),chat:[],summaries:[],boards:0}
  ws.onmessage=({data})=>{
    const b=JSON.parse(data)
    assert.ok(valid(b),JSON.stringify(valid.errors))
    if (b.type==='ball') assert.equal(b.seq,++fan.cursor)
    if (b.type==='leaderboard') fan.boards++
    if (b.type==='chat') fan.chat.push(b.message.text)
    if (b.type==='commentary') {
      assert.ok(b.ballSeq<=fan.cursor && !fan.lines.has(b.ballSeq))
      fan.lines.add(b.ballSeq)
    }
    if (b.type==='innings_summary') {
      assert.ok(b.lastSeq<=fan.cursor)
      assert.ok(!fan.summaries.some(s=>s.lastSeq===b.lastSeq))
      fan.summaries.push(b)
    }
  }
  await once(ws,'open')
  return fan
}
const redis=action=>execFileSync('docker',['compose',action,'redis'],{stdio:'inherit'})
let token
async function post(url,body) {
  const r=await fetch(url,{method:'POST',headers:{'Content-Type':'application/json',
    ...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(body)})
  assert.equal(r.status,200,url)
  return r.json()
}
async function main() {
  const match=await state()
  if (process.argv[2]==='restart') {
    for (const port of [13016,13017]) {
      const f=await connect(port,match.lastSeq)
      await until(()=>f.summaries.length===2)
      assert.deepEqual(f.summaries.map(s=>s.innings),[2,1])
    }
    console.log('Both hubs recovered persisted summaries after restart')
    return
  }
  assert.equal(match.lastSeq,0)
  token=(await post(base+'/api/auth/login',{email:process.env.ADMIN_EMAIL,password:process.env.ADMIN_PASSWORD})).token
  const denied=await fetch('http://127.0.0.1:13017/api/matches/demo/simulate',
    {method:'POST',headers:{Authorization:'Bearer '+token}})
  assert.ok([401,403].includes(denied.status))
  let seq=0
  const bowl=async()=>{
    const {ball}=await post(api+'/simulate')
    assert.equal(ball.seq,++seq)
    return ball
  }
  const a=await connect(13016,0), b=await connect(13017,0)
  await bowl()
  await post(api+'/chat',{text:'Hello both hubs'})
  await until(()=>[a,b].every(f=>f.cursor===1 && f.chat.length===1 && f.lines.size===1))
  let hubs=[]
  for (let retry=0;retry<12;retry++) {
    const sample=await fetch(base+'/api/admin/sockets',{headers:{Authorization:'Bearer '+token}})
    assert.equal(sample.status,200)
    hubs=await sample.json()
    if (hubs.length===2 && hubs.every(h=>h.metrics.sockets>0)) break
    await wait(600)
  }
  assert.deepEqual(hubs.map(h=>h.id).sort(),['Primary','Relay'])
  assert.ok(hubs.every(h=>h.metrics.sockets>0 && h.metrics.maxMs>=0))
  console.log('Both dashboard hubs report live sockets')
  b.ws.close()
  await once(b.ws,'close')
  const observer=await connect(13017,1)
  redis('stop')
  for(let i=0;i<6;i++) await bowl()
  await post(api+'/chat',{text:'During Redis outage'})
  await until(()=>[a,observer].every(f=>f.cursor===7 && f.lines.has(7) &&
    f.chat.includes('During Redis outage')))
  await until(()=>a.lines.size===7)
  const moved=await connect(13016,b.cursor)
  await until(()=>moved.cursor===7)
  redis('start')
  const other=await connect(13017,7)
  await bowl()
  await until(()=>[a,moved,other,observer].every(f=>f.cursor===8))
  assert.deepEqual(observer.chat,['During Redis outage'])
  assert.deepEqual(a.chat,['Hello both hubs','During Redis outage'])
  console.log('Relay outage, chat recovery, six-ball cross-hub replay and live handoff passed')
  const ask=question=>post(api+'/ask',{question})
  assert.match((await ask('Score?')).answer,/Goa are/)
  const analysis=await ask('How has the momentum changed?')
  assert.match(analysis.answer,/^AI analysis: .*Match facts:/)
  assert.deepEqual(await ask('How has the momentum changed?'),analysis)
  assert.match((await ask('Describe the powerplay')).answer,/^AI analysis unavailable. Live facts:/)
  assert.match((await ask('Who is likely to win?')).answer,/2,000 simulations/)
  console.log('Quota saver served cached analysis, local fallback and win forecast with a one-call budget')
  const finals=[]
  let phase=1
  while (seq<400) {
    const ball=await bowl()
    if (ball.gameId===2) break
    if (ball.innings!==phase) {
      phase=ball.innings
      const report=await (await fetch(api+'/analysis')).json()
      assert.equal(report.trend.at(-1).innings,2)
      assert.equal(report.teams[0].name,'Goa')
      assert.equal(report.teams[1].name,'Delhi')
      assert.equal(report.balls.filter(row=>row.innings===1).at(-1).seq,finals[0].seq)
      assert.equal(a.summaries.length,0,'Next innings waited for delayed AI')
    }
    finals[ball.innings-1]=ball
    await wait(15)
  }
  assert.equal((await state()).gameId,2)
  await until(()=>[a,moved,other,observer].every(f=>f.cursor===seq && f.summaries.length===2 && f.boards>0))
  assert.equal(a.summaries.length,2)
  for(const f of [moved,other]) assert.deepEqual(f.summaries,a.summaries)
  for(const s of a.summaries) {
    const last=finals[s.innings-1]
    assert.equal(s.lastSeq,last.seq)
    assert.ok(s.highlights[0].includes(last.totalRuns+'/'+last.totalWickets+' in '+last.overs))
    assert.ok(!s.highlights.join(' ').includes('999'))
  }
  console.log('Both innings validated on all connected sockets',a.summaries)
  const browser=await chromium.launch({channel:'chrome',headless:true})
  try {
    const page=await browser.newPage({viewport:{width:360,height:850}})
    await page.goto(base)
    await page.getByText('Innings 2 highlights',{exact:false}).waitFor({timeout:12000})
    assert.equal(await page.locator('.recap').count(),2)
    assert.equal(await page.locator('.recap[open] li').count(),3)
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
    await page.screenshot({path:'docs/screenshots/mobile-summary.png'})
    await page.locator('header summary').click()
    await page.getByRole('button',{name:'Sign in'}).click()
    await page.getByLabel('Email',{exact:true}).fill(process.env.ADMIN_EMAIL)
    await page.getByLabel('Password',{exact:true}).fill(process.env.ADMIN_PASSWORD)
    await page.getByRole('button',{name:'Sign in'}).click()
    await page.getByRole('button',{name:'Admin',exact:true}).click()
    await page.getByText(/Primary ·/).waitFor()
    await page.getByText(/Relay ·/).waitFor()
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
    await page.screenshot({path:'docs/screenshots/mobile-admin.png',fullPage:true})
  } finally { await browser.close() }
}
try {await main()} finally {for(const ws of sockets) ws.close()}
