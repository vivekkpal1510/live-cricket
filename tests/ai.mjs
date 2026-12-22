import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'
import {once} from 'node:events'

const base=process.env.BASE_URL
const match='/api/matches/demo'
async function post(path,body,token,status=200) {
  const headers={'Content-Type':'application/json'}
  if (token) headers.Authorization='Bearer '+token
  const res=await fetch(base+path,{method:'POST',headers,body:JSON.stringify(body)})
  assert.equal(res.status,status,path+' returned '+res.status)
  return res.json()
}
const login=(email,password)=>post('/api/auth/login',{email,password})
const {token}=await login('fan@example.test',process.env.FAN_PASSWORD)
const admin=await login(process.env.ADMIN_EMAIL,process.env.ADMIN_PASSWORD)
const history=async()=> (await (await fetch(base+match+'/balls?since=0')).json()).balls
const simulate=async()=> (await post(match+'/simulate',undefined,admin.token)).ball
const ask=(question,status)=>post(match+'/ask',{question},token,status)
async function until(check){
  const deadline=Date.now()+16000
  while (!await check()) {
    assert.ok(Date.now()<deadline,'timed out')
    await wait(100)
  }
}

if (process.argv[2]==='outage') {
  assert.equal((await simulate()).seq,4)
  assert.match((await ask('Score?')).answer,/Goa are/)
  assert.match((await ask('How has the momentum changed?')).answer,/AI analysis unavailable.*Goa are/)
  await ask('Unrecognised question?',503)
  assert.match((await ask('which is best bolwer till now ?')).answer,/Best bowler|No legal balls/)
  assert.match((await ask('who is likely to win ??')).answer,/2,000 simulations.*Goa.*Delhi.*tie/)
  await wait(800)
  assert.equal((await history())[3].commentary,undefined)
} else if (process.argv[2]==='restart') {
  await until(async()=>!!(await history())[3].commentary)
  console.log('Pending work recovered after provider outage and backend restart')
} else {
  await post(match+'/ask',{question:'Score?'},undefined,401)
  await ask(' ',400)
  const socket=new WebSocket(base.replace(/^http/,'ws')+'/ws?matchId=demo&since=0')
  const events=[]
  socket.onmessage=e=>events.push({...JSON.parse(e.data),at:Date.now()})
  await once(socket,'open')
  try {
    const start=Date.now()
    await simulate()
    await wait(500)
    await simulate()
    const ball=await simulate()
    const score=await ask('Score?')
    assert.equal(score.answer,'Goa are '+ball.totalRuns+'/'+ball.totalWickets+'.')
    assert.ok(Date.now()-start<4000)
    assert.equal((await history())[0].commentary,undefined)
    for (const question of ['Invent a score','Player?','How many for Ghost?','Winner?','Tomorrow?'])
      assert.deepEqual(await ask(question),{answer:'I can’t answer that from the recorded match data.'})
    const analysis=await ask('How has the momentum changed?')
    assert.match(analysis.answer,/^AI analysis: The recent spell.*Match facts: Goa are .*latest/)
    assert.match((await ask('Describe the powerplay')).answer,/Goa powerplay/)
    assert.equal((await ask('Analyse the innings')).answer,'Match facts: Goa are '+ball.totalRuns+'/'+ball.totalWickets+' after '+ball.overs+' overs against Delhi.')
    await until(()=>events.filter(e=>e.type==='commentary').length>=3)
    const lines=events.filter(e=>e.type==='commentary')
    assert.equal(lines.length,3)
    assert.equal(lines.at(-1).ballSeq,1)
    assert.ok(lines.at(-1).at-start>=5000)
    assert.ok(events.find(e=>e.seq===3).at<lines.at(-1).at)
    for (const b of await history()) {
      const line=lines.find(l=>l.ballSeq===b.seq)
      assert.ok(events.indexOf(line)>events.findIndex(e=>e.seq===b.seq))
      assert.equal(line.text,b.commentary)
      assert.ok(line.text.includes(b.striker) && line.text.includes(b.bowler) && !line.text.includes('999'))
    }
    console.log('Ask, refusals and five-second delay passed. Commentary sequence',lines.map(l=>l.ballSeq))
  } finally {socket.close()}
}
