import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { setTimeout as wait } from 'node:timers/promises'
import Ajv from 'ajv'
import formats from 'ajv-formats'
import SwaggerParser from '@apidevtools/swagger-parser'

const base = process.env.BASE_URL + '/api'
const api = await SwaggerParser.dereference(JSON.parse(readFileSync(new URL('../contracts/openapi.json', import.meta.url))))
const ajv = formats(new Ajv({strict:false}))
const auth = ajv.compile(api.components.schemas.Auth)
const simulation = ajv.compile(api.components.schemas.Simulation)
const error = ajv.compile(api.components.schemas.Error)
const fan = {email: 'fan@example.test', password: process.env.FAN_PASSWORD}
const admin = {email: process.env.ADMIN_EMAIL, password: process.env.ADMIN_PASSWORD}

async function post(path, status, body, token) {
  const headers = {'Content-Type':'application/json'}
  if (token) headers.Authorization = 'Bearer ' + token
  const response = await fetch(base + path, {method:'POST', headers, body:JSON.stringify(body)})
  assert.equal(response.status, status, path + ' returned ' + response.status)
  const data = await response.json()
  const validate = status !== 200 ? error : path.startsWith('/auth/') ? auth : simulation
  assert.ok(validate(data), ajv.errorsText(validate.errors))
  assert.ok(!JSON.stringify(data).includes('passwordHash'))
  assert.equal(response.headers.get('set-cookie'), null)
  return data
}

const signup = (body, status) => post('/auth/signup', status, body)
const login = (body, status=200) => post('/auth/login', status, body)
const simulate = (token, status=200) => post('/matches/demo/simulate', status, undefined, token)

if (process.argv[2] === 'signup') {
  const form = {...fan, name:'  Vivek  ', email:' Fan@Example.Test '}
  for (const invalid of [
    {role:'admin'}, {name:' '}, {email:'bad'}, {password:'short'},
    {password:'é'.repeat(37)}, {password:12345678}, {name:'n'.repeat(61)}
  ]) await signup({...form,...invalid},400)
  const session = await signup(form,200)
  assert.equal(session.user.email,fan.email)
  assert.equal(session.user.name,'Vivek')
  assert.equal(session.user.role,'fan')
  assert.ok(session.token.length > 0)
  await signup({...fan,name:'Duplicate'},409)
  await signup({...admin,name:'Duplicate'},409)
  const race = await Promise.all(['Race', 'race'].map(name =>
    fetch(base + '/auth/signup', {
      method:'POST', headers:{'Content-Type':'application/json'},
      body:JSON.stringify({...fan,name,email:name + '@example.test'})
    })))
  assert.deepEqual(race.map(r => r.status).sort(),[200,409])
  for (const res of race) {
    const data = await res.json()
    assert.ok(res.status === 200 ? auth(data) && data.user.role === 'fan' : error(data))
  }
  await simulate(session.token,403)
  console.log('Signup validation, normalized unique email and fan role passed')
} else {
  await login({...fan,password:'incorrect-password'},401)
  await login({...fan,role:'admin'},400)
  const session = await login({...fan,email:' FAN@example.test '})
  assert.equal(session.user.role,'fan')
  assert.equal(session.user.email,fan.email)
  const root = await login(admin)
  assert.equal(root.user.role,'admin')
  await simulate(undefined,401)
  await simulate('invalid',401)
  const [header,payload,signature] = root.token.split('.')
  const altered = (signature[0] === 'A' ? 'B' : 'A') + signature.slice(1)
  await simulate([header,payload,altered].join('.'),401)
  await simulate(session.token,403)
  await post('/matches/unknown/simulate',404,undefined,root.token)
  const {ball:first} = await simulate(root.token)
  assert.equal(first.matchId,'demo')

  // Keep overlapping batches running for longer than a scheduled interval.
  const sent = new Map([[first.seq,first]])
  const deadline = Date.now() + 3100
  do {
    const batch = await Promise.all(Array.from({length:3}, () => simulate(root.token)))
    for (const {ball} of batch) {
      assert.ok(!sent.has(ball.seq))
      sent.set(ball.seq,ball)
    }
    await wait(150)
  } while (Date.now() < deadline)
  const {ball:last} = await simulate(root.token)
  assert.ok(!sent.has(last.seq))
  sent.set(last.seq,last)
  const res = await fetch(base + '/matches/demo/balls?since=' + (first.seq-1))
  assert.equal(res.status,200)
  const {balls} = await res.json()
  let scheduled = 0
  for (const [index,ball] of balls.entries()) {
    assert.equal(ball.seq,first.seq+index)
    if (sent.has(ball.seq)) assert.deepEqual(ball,sent.get(ball.seq))
    else if (ball.seq < last.seq) scheduled++
  }
  assert.ok(scheduled > 0)
  assert.equal(last.seq-first.seq+1,sent.size+scheduled)
  assert.ok(balls.at(-1).seq >= last.seq)
  console.log('Verified persisted login, access rules and ordered deliveries',
    {first:first.seq,last:last.seq,admin:sent.size,scheduled})
}
