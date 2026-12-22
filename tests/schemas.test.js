import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import Ajv from 'ajv'
import formats from 'ajv-formats'
import SwaggerParser from '@apidevtools/swagger-parser'

const read = name => JSON.parse(readFileSync(new URL('../contracts/' + name + '.json', import.meta.url)))
const fixtures = read('fixtures')
const ajv = formats(new Ajv({ strict: false }))
const frame = ajv.compile(read('events.schema'))

test('OpenAPI resolves and all response examples match their types', async () => {
  const api = await SwaggerParser.validate(read('openapi'))
  assert.equal(Object.keys(api.paths).length, 10)
  for (const [name, example] of Object.entries(fixtures)) {
    if (name === 'frames') continue
    const validate = ajv.compile(api.components.schemas[name])
    assert.ok(validate(example), name + ajv.errorsText(validate.errors))
  }
  assert.equal(ajv.compile(api.components.schemas.Auth)({
    ...fixtures.Auth, user: {...fixtures.Auth.user, passwordHash:'forbidden'}
  }), false)
  const predict = ajv.compile(api.components.schemas.Predict)
  for (const bucket of ['0-5','6-10','11+','0–5','6–10','12+']) {
    assert.equal(predict({innings:1,over:2,bucket}), bucket !== '12+')
  }
})

test('all five native frames match both contracts', async () => {
  const api = await SwaggerParser.dereference(read('openapi'))
  const validate = ajv.compile(api.components.schemas.Frame)
  assert.equal(fixtures.frames.length, 5)
  for (const event of fixtures.frames) {
    assert.ok(frame(event), ajv.errorsText(frame.errors))
    assert.ok(validate(event), ajv.errorsText(validate.errors))
  }
})

test('reject wrapped balls, malformed cursors and chat containing email', () => {
  const [ball, , chat] = fixtures.frames
  assert.equal(frame({type:'ball',data:ball}), false)
  for (const seq of [-1,0,1.5,'16']) assert.equal(frame({...ball,seq}), false)
  assert.equal(frame({...chat,message:{...chat.message,email:'a@example.org'}}), false)
})

test('summary is additive and requires three highlights in both contracts',async()=>{
  const api=await SwaggerParser.dereference(read('openapi'))
  const summary={type:'innings_summary',matchId:'demo',gameId:1,innings:1,lastSeq:128,highlights:['Score','Leader','Boundaries']}
  for (const validate of [frame,ajv.compile(api.components.schemas.Frame)]) {
    assert.ok(validate(summary))
    assert.equal(validate({...summary,highlights:['Score']}),false)
    assert.equal(validate({...summary,seq:128}),false)
  }
})
