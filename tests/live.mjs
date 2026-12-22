import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { setTimeout as wait } from 'node:timers/promises'
import Ajv from 'ajv'
import formats from 'ajv-formats'
import SwaggerParser from '@apidevtools/swagger-parser'

const base = process.env.BASE_URL
const previous = Number(process.argv[2] ?? 0)
const api = await SwaggerParser.dereference(JSON.parse(readFileSync(new URL('../contracts/openapi.json', import.meta.url))))
const ajv = formats(new Ajv({strict: false}))
const frames = ajv.compile(JSON.parse(readFileSync(new URL('../contracts/events.schema.json', import.meta.url))))
const matches = ajv.compile(api.components.schemas.Matches)
const balls = '/demo/balls'

async function get(path, status = 200) {
  const res = await fetch(base + '/api/matches' + path)
  assert.equal(res.status, status, path)
  const data = await res.json()
  if (status !== 200) {
    assert.ok(data.error.code && data.error.message)
  }
  return data
}

async function snapshot() {
  const data = await get('')
  assert.ok(matches(data), ajv.errorsText(matches.errors))
  assert.equal(data.matches.length, 1)
  assert.equal(data.matches[0].id, 'demo')
  return data.matches[0]
}

// No connected readers for this entire interval.
const start = await snapshot()
assert.ok(start.lastSeq >= previous)
await wait(previous ? 5500 : 18000)
const end = await snapshot()
const history = (await get(balls)).balls
assert.ok(history.length >= end.lastSeq)
let runs = 0, wickets = 0, legal = 0, last
for (const [index, b] of history.entries()) {
  assert.ok(frames(b), ajv.errorsText(frames.errors))
  assert.equal(b.seq, index + 1)
  assert.equal(b.matchId, 'demo')
  assert.ok(!('commentaryStatus' in b))
  if (last && (last.innings !== b.innings || last.gameId !== b.gameId)) {
    runs = wickets = legal = 0
  }
  assert.equal(b.over, Math.floor(legal / 6) + 1)
  assert.equal(b.ball, legal % 6 + 1)
  runs += b.runs + b.extras
  wickets += Number(b.isWicket)
  legal += Number(b.isLegal)
  assert.equal(b.totalRuns, runs)
  assert.equal(b.totalWickets, wickets)
  assert.equal(b.legalBalls, legal)
  assert.equal(b.overs, Math.floor(legal / 6) + '.' + legal % 6)
  assert.equal(b.runRate, legal ? 6 * runs / legal : 0)
  last = b
}
const latest = history[end.lastSeq - 1]
assert.equal(end.runs, latest.totalRuns)
assert.equal(end.wickets, latest.totalWickets)
assert.equal(end.legalBalls, latest.legalBalls)
const sample = history.slice(start.lastSeq, end.lastSeq)
const gaps = sample.slice(1).map((b,i) => Date.parse(b.occurredAt) - Date.parse(sample[i].occurredAt))
console.error(JSON.stringify({previous, start:start.lastSeq, end:end.lastSeq, count:sample.length, gaps}))
assert.ok(sample.length >= (previous ? 2 : 7))
assert.ok(gaps.every(ms => ms > 0 && ms <= 3000))
const cursor = end.lastSeq - 2
const tail = (await get(balls + '?since=' + cursor)).balls
assert.deepEqual(tail.slice(0,2), history.slice(cursor, end.lastSeq))
assert.equal(tail[0].seq, cursor + 1)
for (let i = 0; i < 3; i++) {
  const seq = (await snapshot()).lastSeq
  const result = await get(balls + '?since=' + seq)
  if (!result.balls.length || i === 2) {
    assert.deepEqual(result, {balls: []})
    break
  }
}
for (const value of ['-1','1.1','abc','','1&since=2','999999999999999999999','99999999']) {
  await get(balls + '?since=' + value, 400)
}
await get('/missing/balls', 404)
const admin = await fetch(base + '/api/matches/demo/simulate', {method:'POST'})
assert.equal(admin.status,401)
console.log(end.lastSeq)
