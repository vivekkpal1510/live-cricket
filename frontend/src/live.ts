import { useEffect, useState } from 'react'

type Score = { gameId:number; innings:number; overs:string; runRate:number; legalBalls:number }
export type Match = Score & {
  id:string; battingTeam:string; bowlingTeam:string; runs:number; wickets:number
  target:number|null; lastSeq:number; nextPrediction:{innings:number;over:number}|null
}
export type Ball = Score & {
  commentary?:string; type:'ball'; matchId:string; seq:number; over:number; ball:number; striker:string
  bowler:string; runs:number; extras:number; extraType:string|null; isLegal:boolean
  isWicket:boolean; totalRuns:number; totalWickets:number; occurredAt:string
}
export type Feed = { match?:Match; cursor:number; balls:Ball[] }
export type Ranking = {gameId:number;leaderboard:{userId:string;name:string;rank:number;points:number}[]}
export type ChatMessage = {id:string;matchId:string;userId:string;name:string;text:string;createdAt:string}
export function mergeChat(current:ChatMessage[],incoming:ChatMessage[]) {
  const rows = new Map(current.map(row=>[row.id,row]))
  for (const row of incoming) if (row.matchId === 'demo') rows.set(row.id,row)
  return [...rows.values()].sort((a,b)=>Date.parse(a.createdAt)-Date.parse(b.createdAt) ||
    a.id.localeCompare(b.id)).slice(-100)
}
export type Summary = {type:'innings_summary'; matchId:string; gameId:number; innings:number; lastSeq:number; highlights:string[]}
export function mergeSummary(current:Summary[],frame:Summary,cursor:number) {
  if (frame.matchId!=='demo' || ![1,2].includes(frame.innings) || !Number.isSafeInteger(frame.lastSeq)
    || frame.lastSeq>cursor || !Array.isArray(frame.highlights) || frame.highlights.length!==3
    || !frame.highlights.every(h=>typeof h==='string' && h.length)
    || current.some(s=>s.gameId===frame.gameId && s.innings===frame.innings)) return current
  return [...current,frame].sort((a,b)=>b.lastSeq-a.lastSeq).slice(0,2)
}
type View = Feed & { summaries?:Summary[]; messages?:ChatMessage[]; chatError?:boolean; approved?:(message:ChatMessage)=>void; ranking?:Ranking; rankingError?:boolean; connection:'Connecting'|'Live'|'Reconnecting'|'Offline' }

type Line = {matchId:string;gameId:number;ballSeq:number;text:string}
export function mergeLine(feed:Feed,line:Line):Feed {
  return {...feed,balls:feed.balls.map(b=>
    b.matchId===line.matchId && b.gameId===line.gameId && b.seq===line.ballSeq && !b.commentary
      ? {...b,commentary:line.text} : b)}
}

export function snapshot(feed:Feed, match:Match):Feed {
  if (match.lastSeq < Math.max(feed.cursor, feed.match?.lastSeq ?? 0)) return feed
  return {...feed,match}
}

export function apply(feed:Feed, b:Ball):Feed {
  if (b.matchId !== 'demo' || !Number.isSafeInteger(b.seq)) throw Error('Invalid ball')
  if (b.seq <= feed.cursor) return feed
  if (b.seq !== feed.cursor + 1) throw Error('Missing delivery')
  let match = feed.match
  if (match && b.seq > match.lastSeq && b.gameId === match.gameId && b.innings === match.innings) {
    match = {...match, lastSeq:b.seq, runs:b.totalRuns, wickets:b.totalWickets,
      legalBalls:b.legalBalls, overs:b.overs, runRate:b.runRate}
  }
  return {cursor:b.seq, match, balls:[b,...feed.balls].slice(0,100)}
}

async function get<T>(path:string):Promise<T> {
  const res = await fetch(path,{signal:AbortSignal.timeout(8000)})
  if (!res.ok) throw Error('Request failed')
  return res.json()
}

export function subscribe(render:(state:View)=>void) {
  let feed:Feed = {cursor:0, balls:[]}
  let connection:View['connection'] = 'Connecting'
  let socket:WebSocket|undefined
  let retry:number|undefined
  let watchdog:number|undefined
  let failures = 0
  let initialized = false
  let generation = 0
  let summaries:Summary[] = []
  let ranking:Ranking|undefined
  let rankingError = false
  let revision = 0
  let messages:ChatMessage[]|undefined
  let chatError = false
  const approved = (message:ChatMessage) => {
    messages = mergeChat(messages ?? [],[message])
    publish()
  }
  const publish = () => render({...feed,summaries,connection,ranking,rankingError,messages,chatError,approved})
  async function recoverLines(version:number) {
    const oldest = feed.balls.at(-1)
    if (!oldest) return
    try {
      const {balls} = await get<{balls:Ball[]}>('/api/matches/demo/balls?since='+(oldest.seq-1))
      if (version !== generation) return
      for (const b of balls) if (b.commentary) {
        feed = mergeLine(feed,{...b,ballSeq:b.seq,text:b.commentary})
      }
      publish()
    } catch {
      if (version===generation) window.setTimeout(()=>{
        if (version===generation) void recoverLines(version)
      },5000)
    }
  }

  async function loadChat(version:number) {
    try {
      const result = await get<{messages:ChatMessage[]}>('/api/matches/demo/chat?limit=50')
      if (version !== generation) return
      messages = mergeChat(messages ?? [],result.messages)
      chatError = false
    } catch {
      if (version !== generation) return
      chatError = true
    }
    publish()
  }
  async function loadRanks(version:number) {
    const before = revision
    try {
      const result = await get<Ranking>('/api/matches/demo/leaderboard')
      if (version !== generation || revision !== before) return
      ranking = result
      rankingError = false
    } catch {
      if (version !== generation || revision !== before) return
      rankingError = true
    }
    publish()
  }

  function close() {
    generation++
    window.clearTimeout(watchdog)
    socket?.close()
    socket = undefined
  }

  function reconnect() {
    close()
    connection = navigator.onLine ? 'Reconnecting' : 'Offline'
    publish()
    const delay = Math.min(15000,500*2**Math.min(failures++,6))
    retry = window.setTimeout(connect,delay*(.75+Math.random()*.25))
  }

  async function refresh(version:number) {
    const {matches} = await get<{matches:Match[]}>('/api/matches')
    if (version !== generation) return
    const match = matches.find(m=>m.id === 'demo')
    if (!match) throw Error('Missing demo')
    feed = snapshot(feed,match)
    publish()
    return match
  }

  function armTimeout() {
    window.clearTimeout(watchdog)
    watchdog = window.setTimeout(reconnect,12000)
  }

  async function connect() {
    const version = ++generation
    try {
      const match = await refresh(version)
      if (!match || version !== generation) return
      if (!initialized || match.lastSeq < feed.cursor) {
        // A fresh page only needs recent history. A restored database may have a lower watermark.
        summaries = []
        const since = Math.max(0,match.lastSeq-60)
        const {balls} = await get<{balls:Ball[]}>('/api/matches/demo/balls?since='+since)
        if (version !== generation) return
        feed = balls.reduce(apply,{match,cursor:since,balls:[]} as Feed)
        initialized = true
        publish()
      }
      const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:'
      const ws = new WebSocket(scheme+'//'+location.host+'/ws?matchId=demo&since='+feed.cursor)
      socket = ws
      armTimeout()
      ws.onopen = () => {
        if (version !== generation) return
        connection = 'Live'
        void recoverLines(version)
        void loadChat(version)
        void loadRanks(version)
        publish()
        // An innings can change between the initial snapshot and REST history.
        if (feed.match && feed.match.lastSeq < feed.cursor) {
          refresh(version).catch(()=>{ if (version === generation) reconnect() })
        }
      }
      ws.onclose = ws.onerror = () => { if (version === generation) reconnect() }
      ws.onmessage = event => {
        if (version !== generation) return
        try {
          const frame = JSON.parse(event.data)
          if (frame.type === 'ball') {
            feed = apply(feed,frame)
            failures = 0
            armTimeout()
            publish()
          } else if (frame.type === 'innings_summary') {
            summaries = mergeSummary(summaries,frame,feed.cursor)
            publish()
          } else if (frame.type === 'commentary') {
            feed = mergeLine(feed,frame)
            publish()
          } else if (frame.type === 'chat' && frame.matchId === 'demo') {
            approved(frame.message)
          } else if (frame.type === 'leaderboard' && frame.matchId === 'demo') {
            if (frame.gameId < (feed.match?.gameId ?? 0)) return
            revision++
            ranking = frame
            rankingError = false
            publish()
          } else if (frame.type === 'match_updated') {
            refresh(version).catch(()=>{ if (version === generation) reconnect() })
          }
        } catch { reconnect() }
      }
    } catch {
      if (version === generation) reconnect()
    }
  }

  const reload = () => {
    const version = generation
    refresh(version).catch(()=>{ if (version === generation && socket) reconnect() })
    void loadRanks(version)
    void loadChat(version)
  }
  window.addEventListener('refresh-match',reload)
  void connect()
  return () => {
    window.removeEventListener('refresh-match',reload)
    window.clearTimeout(retry)
    close()
  }
}

export function useLive() {
  const [view,setView] = useState<View>({cursor:0,balls:[],connection:'Connecting'})
  useEffect(()=>subscribe(setView),[])
  return view
}
