import {useEffect, useState} from 'react'
import type {Ball} from './live'

type Team = {name:string;players:{name:string}[]}
type Point = {innings:number;overs:string;first:number;second:number;tie:number}
type Data = {gameId:number;lastSeq:number;teams:Team[];balls:Ball[];trend:Point[]}

export function useReport<T>(url:string, revision:number, token?:string) {
  const [data,setData] = useState<T>()
  const [error,setError] = useState('')
  const [retry,setRetry] = useState(0)
  useEffect(()=>{
    const abort = new AbortController()
    fetch(url,{headers:token?{Authorization:'Bearer '+token}:{},
      signal:AbortSignal.any([abort.signal,AbortSignal.timeout(8000)])})
      .then(res=>{
        if (!res.ok) throw Error(res.status===401?'Please sign in again.':'Could not refresh this view.')
        return res.json()
      }).then(result=>{
        if (!abort.signal.aborted) {setData(result);setError('')}
      }).catch(e=>{
        if (!abort.signal.aborted) setError(e.message)
      })
    return ()=>abort.abort()
  },[url,revision,token,retry])
  const notice = error ? <p role="alert">{error} <button className="secondary" onClick={()=>setRetry(n=>n+1)}>Retry</button></p>
    : !data ? <p role="status">Loading…</p> : null
  return {data,notice}
}

export function inningsStats(rows:Ball[]) {
  const bat = new Map<string,{runs:number;balls:number;fours:number;sixes:number;out?:string}>()
  const bowl = new Map<string,{runs:number;balls:number;wickets:number;extras:number}>()
  const overs:number[] = []
  let stand=0, legal=0
  for (const b of rows) {
    const player = bat.get(b.striker) ?? {runs:0,balls:0,fours:0,sixes:0}
    player.runs+=b.runs
    if (b.extraType!=='wide') player.balls++
    if (b.runs===4) player.fours++
    if (b.runs===6) player.sixes++
    if (b.isWicket) player.out=b.bowler
    bat.set(b.striker,player)
    const bowler = bowl.get(b.bowler) ?? {runs:0,balls:0,wickets:0,extras:0}
    bowler.runs+=b.runs+b.extras
    bowler.extras+=b.extras
    if (b.isLegal) bowler.balls++
    if (b.isWicket) bowler.wickets++
    bowl.set(b.bowler,bowler)
    overs[b.over-1]=(overs[b.over-1]??0)+b.runs+b.extras
    stand+=b.runs+b.extras
    if (b.isLegal) legal++
    if (b.isWicket) stand=legal=0
  }
  return {bat,bowl,overs,stand,legal}
}

function Card({rows,team,current}:{rows:Ball[];team:Team;current:boolean}) {
  const {bat,bowl,stand,legal}=inningsStats(rows)
  const last=rows.at(-1)
  if (!last) return <p>Waiting for the first ball.</p>
  const falls=rows.filter(b=>b.isWicket)
  const extras=rows.reduce((sum,b)=>sum+b.extras,0)
  const wides=rows.filter(b=>b.extraType==='wide').length
  const unseen=team.players.filter(p=>!bat.has(p.name)).map(p=>p.name)
  return <>
    <div className="strip"><strong>{team.name} · {last.totalRuns}/{last.totalWickets}</strong>{last.overs} overs</div>
    <table><caption>Batting</caption>
      <thead><tr><th>Batter</th><th>R</th><th>B</th><th>4s</th><th>6s</th><th>SR</th></tr></thead>
      <tbody>{[...bat].map(([name,p])=><tr key={name}><td>{name}<small>{p.out?'Out · '+p.out:'Not out'}</small></td>
        <td>{p.runs}</td><td>{p.balls}</td><td>{p.fours}</td><td>{p.sixes}</td><td>{p.balls?(100*p.runs/p.balls).toFixed(1):'—'}</td></tr>)}</tbody>
    </table>
    <p>Extras {extras} · {wides} wides · {extras-wides} no-balls</p>
    {current && <p>Current stand · {stand} runs off {legal} legal balls</p>}
    {!!unseen.length && <p>Yet to face · {unseen.join(', ')}</p>}
    <table><caption>Bowling</caption>
      <thead><tr><th>Bowler</th><th>O</th><th>R</th><th>W</th><th>Ext</th><th>Econ</th></tr></thead>
      <tbody>{[...bowl].map(([name,p])=><tr key={name}><td>{name}</td><td>{Math.floor(p.balls/6)}.{p.balls%6}</td>
        <td>{p.runs}</td><td>{p.wickets}</td><td>{p.extras}</td><td>{p.balls?(6*p.runs/p.balls).toFixed(2):'—'}</td></tr>)}</tbody>
    </table>
    <h3>Fall of wickets</h3>
    {!falls.length && <p>No wickets yet.</p>}
    {falls.map(b=><p key={b.seq}>{b.totalRuns}/{b.totalWickets} · {b.striker} · {b.overs} overs</p>)}
  </>
}

function Charts({data,rows}:{data:Data;rows:Ball[]}) {
  const {overs}=inningsStats(rows)
  const high=Math.max(1,...overs)
  const [over,setOver]=useState<{innings:number;number:number}>()
  const selectedOver=over?.innings===rows[0]?.innings?over?.number:undefined
  const [selected,select]=useState<number>()
  const points=data.trend
  const index=Math.min(selected??points.length-1,points.length-1)
  const point=points[index]??points.at(-1)!
  const x=(i:number)=>4+292*i/Math.max(1,points.length-1)
  return <>
    <h3>Runs per over</h3>
    {!overs.length ? <p>No deliveries yet.</p> : <div className="bars">{overs.map((runs,i)=>
      <button key={i} aria-pressed={selectedOver===i+1}
        onClick={()=>setOver(selectedOver===i+1?undefined:{innings:rows[0].innings,number:i+1})}>
        <span>{runs}</span><span className="sr"> runs in over </span><i style={{height:Math.max(2,80*runs/high)}}/>{i+1}</button>)}</div>}
    {!!overs.length && !selectedOver && <p>Select an over to see each delivery.</p>}
    {selectedOver && <div className="breakdown"><strong>Over {selectedOver} · {overs[selectedOver-1]} runs</strong>
      {rows.filter(b=>b.over===selectedOver).map(b=><p key={b.seq}>{b.over}.{b.ball} · {b.bowler} to {b.striker} · {b.isWicket?'Wicket':b.extraType??b.runs}</p>)}
    </div>}
    <h3>Win probability · both innings</h3>
    <div className="figures">{(['first','second'] as const).map((k,i)=>
      <div key={k}>{data.teams[i].name}<strong>{point[k].toFixed(1)}%</strong></div>)}
      <div>Tie<strong>{point.tie.toFixed(1)}%</strong></div></div>
    <svg viewBox="0 0 300 110" role="img" aria-label="Estimated win chances by over. Choose a point below to read the percentages.">
      {[5,55,105].map(y=><path key={y} stroke="#396459" d={'M4 '+y+'h292'}/>)}
      {(['first','second'] as const).map((key,i)=><g key={key} color={i?'#85d9ff':'#cff879'}>
        <polyline fill="none" stroke="currentColor" strokeWidth="2" strokeDasharray={i?'5 3':undefined}
          points={points.map((p,j)=>x(j)+','+(105-p[key])).join(' ')}/>
        <circle cx={x(index)} cy={105-point[key]} r="3.5" fill="currentColor"/>
      </g>)}
    </svg>
    {points.length>1 && <input type="range" min={0} max={points.length-1} value={index} aria-label="Forecast by over"
      onChange={e=>select(+e.target.value===points.length-1?undefined:+e.target.value)}/>}
    <p>Innings {point.innings} · {point.overs} overs {selected===undefined?'· Latest':<button className="secondary" onClick={()=>select(undefined)}>Follow live</button>}</p>
    <p>Estimated from 2,000 simulations at each over break and the latest ball. Solid line for {data.teams[0].name}, dashed for {data.teams[1].name}.</p>
  </>
}

export function Insights({seq,charts}:{seq:number;charts:boolean}) {
  const {data,notice}=useReport<Data>('/api/matches/demo/analysis',seq)
  const [choice,choose]=useState<number>()
  const current=data?.trend.at(-1)?.innings??1
  const innings=choice??current
  const rows=data?.balls.filter(b=>b.innings===innings)??[]
  return <section className="panel insight">
    <h2>{charts?'Match trends':'Scorecard'}</h2>
    {notice}
    {data && <>
      <div className="switch">{data.teams.slice(0,current).map((team,i)=>
        <button key={team.name} aria-pressed={innings===i+1} onClick={()=>choose(i+1)}>{team.name} · {i+1}</button>)}</div>
      {charts?<Charts data={data} rows={rows}/>:<Card rows={rows} team={data.teams[innings-1]} current={innings===current}/>}
    </>}
  </section>
}
