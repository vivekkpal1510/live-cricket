import {useEffect,useState} from 'react'
import type {Ball} from './live'

export function outcome(b:Ball) {
  if (!b.isLegal) return b.extraType==='wide'?'Wide':'No-ball'
  if (b.isWicket) return 'Wicket'
  return ['Dot ball','One run','Two runs','Three runs','Four','','Six'][b.runs] || b.runs+' runs'
}

export function Badge({ball:b}:{ball:Ball}) {
  const mark=b.isWicket?'W':!b.isLegal?b.extraType==='wide'?'Wd':'Nb':b.runs
  return <span className={'badge '+(b.isWicket?'out':!b.isLegal?'extra':b.runs===6?'six':b.runs===4?'four':b.runs===0?'dot':'')} role="img" aria-label={outcome(b)}>{mark}</span>
}

export function DeliveryLog({game,balls}:{game:number;balls:Ball[]}) {
  const [older,setOlder]=useState<Ball[]>([])
  const [failed,setFailed]=useState(false)
  const [retry,setRetry]=useState(0)
  const [paused,setPaused]=useState<Ball[]|null>(null)
  useEffect(()=>{
    const controller=new AbortController()
    setFailed(false)
    fetch('/api/matches/demo/analysis',{signal:AbortSignal.any([controller.signal,AbortSignal.timeout(8000)])})
      .then(res=>{if(!res.ok) throw Error();return res.json()})
      .then(data=>{if(data.gameId===game && !controller.signal.aborted) setOlder(data.balls)})
      .catch(()=>{if(!controller.signal.aborted) setFailed(true)})
    return ()=>controller.abort()
  },[game,retry])
  // Retain deliveries as they leave the socket's rolling window.
  useEffect(()=>{
    const oldest=balls.at(-1)
    if (oldest?.gameId===game) setOlder(rows=>(rows.at(-1)?.seq??0)>=oldest.seq?rows:[...rows,oldest])
  },[balls,game])
  const rows=new Map(older.map(b=>[b.seq,b]))
  for(const b of balls) if(b.gameId===game && (b.commentary || !rows.get(b.seq)?.commentary)) rows.set(b.seq,b)
  const displayed=paused??[...rows.values()].sort((a,b)=>b.seq-a.seq)
  return <section className="history" aria-label="Ball-by-ball feed">
    <div className="feed-title"><h2>Ball by ball</h2>
      <button className="secondary" disabled={!displayed.length} onClick={()=>setPaused(paused?null:displayed)}>
        {paused?'Resume feed':'Pause feed'}</button></div>
    {paused && <p role="status">Feed paused. The score is still live.</p>}
    {failed && <p role="alert">Earlier balls unavailable. <button onClick={()=>setRetry(n=>n+1)}>Retry</button></p>}
    {!displayed.length && <p>Waiting for the first delivery…</p>}
    <ol>{displayed.map((b,i)=><li key={b.seq}>
      {displayed[i-1]?.innings!==b.innings && <h3>Game {game} · Innings {b.innings}</h3>}
      <div className="delivery">
        <span className="slot">{b.over}.{b.ball}</span><Badge ball={b}/>
        <div>{b.bowler} to {b.striker}<small>{outcome(b)}</small>
          <small className={b.commentary?'line':'waiting'}>{b.commentary??'Commentary pending…'}</small></div>
        <strong>{b.totalRuns}/{b.totalWickets}</strong>
      </div>
    </li>)}</ol>
  </section>
}
