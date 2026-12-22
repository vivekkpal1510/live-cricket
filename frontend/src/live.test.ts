// @vitest-environment jsdom
import {afterEach, expect, test, vi} from 'vitest'
import {mergeSummary, mergeLine, apply, snapshot, subscribe, type Ball, type Match} from './live'

const match:Match = {id:'demo', battingTeam:'Goa', bowlingTeam:'Delhi',gameId:1,innings:1,
  overs:'0.1',legalBalls:1,runRate:6,runs:1,wickets:0,lastSeq:1,target:null,nextPrediction:null}
function ball(seq:number):Ball {
  return {type:'ball',matchId:'demo',gameId:1,seq,innings:1,over:1,ball:seq,
    striker:'Asha',bowler:'Dev',runs:1,extras:0,extraType:null,isLegal:true,isWicket:false,
    totalRuns:seq,totalWickets:0,legalBalls:seq,overs:'0.'+seq,runRate:6,occurredAt:'2026-01-01T00:00:00Z'}
}

test('snapshot and application cursors advance independently',()=>{
  const start = {cursor:0,balls:[],match}
  const ahead = snapshot(start,{...match,lastSeq:3,runs:3})
  const first = apply(ahead,ball(1))
  expect(first.cursor).toBe(1)
  expect(first.match?.runs).toBe(3)
  expect(snapshot(first,match)).toBe(first)
  expect(apply(first,ball(1))).toBe(first)
  expect(()=>apply(first,ball(3))).toThrow()
  const fourth = [2,3,4].map(ball).reduce(apply,first)
  expect(fourth.match?.runs).toBe(4)
  expect(fourth.balls.map(b=>b.seq)).toEqual([4,3,2,1])
})

afterEach(()=>{ vi.useRealTimers(); vi.unstubAllGlobals() })

test('replays from the contiguous cursor after a gap even if the snapshot advanced',async()=>{
  vi.useFakeTimers()
  const sockets:Fake[] = []
  class Fake {
    onopen = ()=>{}
    onmessage = (_:{data:string})=>{}
    close = vi.fn()
    constructor(readonly url:string){ sockets.push(this) }
    send(data:unknown){ this.onmessage({data:JSON.stringify(data)}) }
  }
  vi.stubGlobal('WebSocket',Fake)
  let lastSeq = 1
  vi.stubGlobal('fetch',vi.fn(async (url:string)=> Response.json(url === '/api/matches' ?
    {matches:[{...match,lastSeq,runs:lastSeq}]} : {balls:[ball(1)]})))
  const update = vi.fn()
  const cleanup = subscribe(update)
  await vi.advanceTimersByTimeAsync(0)
  expect(sockets[0].url).toContain('/ws?matchId=demo&since=1')
  sockets[0].onopen()
  sockets[0].send(ball(2))
  lastSeq = 4
  sockets[0].send({type:'match_updated',lastSeq:4})
  await vi.advanceTimersByTimeAsync(0)
  sockets[0].send(ball(4))
  expect(sockets[0].close).toHaveBeenCalledOnce()
  await vi.advanceTimersByTimeAsync(600)
  expect(sockets[1].url).toContain('since=2')
  sockets[1].onopen()
  sockets[1].send(ball(3))
  sockets[1].send(ball(4))
  expect(update.mock.lastCall?.[0].balls.map((b:Ball)=>b.seq)).toEqual([4,3,2,1])
  cleanup()
  expect(sockets[1].close).toHaveBeenCalledOnce()
})

test('late lines match game and sequence without moving the cursor',()=>{
  const feed = {cursor:2,balls:[ball(2),ball(1)]}
  const line = {matchId:'demo',gameId:1,ballSeq:2,text:'Second'}
  const second = mergeLine(feed,line)
  expect(mergeLine(second,{...line,gameId:2,ballSeq:1})).toEqual(second)
  const both = mergeLine(second,{...line,ballSeq:1,text:'First'})
  expect(both.cursor).toBe(2)
  expect(both.balls.map(b=>b.commentary)).toEqual(['Second','First'])
})

test('replayed summaries deduplicate and late highlights stay in innings order',()=>{
  const s={type:'innings_summary' as const,matchId:'demo',gameId:1,innings:2,lastSeq:250,highlights:['a','b','c']}
  expect(mergeSummary([],s,249)).toEqual([])
  const latest=mergeSummary([],s,250)
  expect(mergeSummary(latest,s,250)).toBe(latest)
  const both=mergeSummary(latest,{...s,innings:1,lastSeq:128},250)
  expect(both.map(item=>item.innings)).toEqual([2,1])
  expect(mergeSummary(both,{...s,gameId:2,lastSeq:371},371).map(item=>item.lastSeq)).toEqual([371,250])
})
