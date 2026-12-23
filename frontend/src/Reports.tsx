import {useEffect, useState} from 'react'
import {useReport} from './Insights'

type Pick = {gameId:number;innings:number;over:number;bucket:string;status:string;points:number|null;runs:number|null}

export function accuracy(picks:Pick[]) {
  const scored=picks.filter(p=>p.status==='scored')
  const exact=scored.filter(p=>p.points===10).length
  const miss=scored.findIndex(p=>p.points!==10)
  return {exact,total:scored.length,streak:miss<0?scored.length:miss}
}

export function History({token,seq}:{token:string;seq:number}) {
  const {data,notice}=useReport<{picks:Pick[]}>('/api/matches/demo/predictions/mine',seq,token)
  const picks=data?.picks??[]
  const {total,exact,streak}=accuracy(picks)
  return <section className="panel insight">
    <h2>My predictions</h2>
    {notice}
    {data && (!picks.length?<p>Your first prediction will appear here.</p>:<>
      <div className="figures">
        <div>Exact<strong>{exact}/{total}</strong></div>
        <div>Accuracy<strong>{total?Math.round(100*exact/total)+'%':'—'}</strong></div>
        <div>Streak<strong>{streak}</strong></div>
      </div>
      <p>Latest 100 picks. Only settled picks count toward accuracy and consecutive exact results.</p>
      <table><thead><tr><th>Game</th><th>Inn. / Over</th><th>Pick</th><th>Runs</th><th>Points</th></tr></thead>
        <tbody>{picks.map(p=><tr key={[p.gameId,p.innings,p.over].join('-')}>
          <td>{p.gameId}</td><td>{p.innings} / {p.over}</td><td>{p.bucket}</td><td>{p.runs??'—'}</td>
          <td className={p.points===10?'mine':''}>{p.points??p.status}</td>
        </tr>)}</tbody>
      </table>
    </>)}
  </section>
}

type Sample = {id:string;sampledAt:string;metrics:{sockets:number;queued:number;sends:number;meanMs:number;maxMs:number}}
export function Admin({token}:{token:string}) {
  const [tick,setTick]=useState(0)
  useEffect(()=>{
    const timer=setInterval(()=>setTick(n=>n+1),5000)
    return ()=>clearInterval(timer)
  },[])
  const {data,notice}=useReport<Sample[]>('/api/admin/sockets',tick,token)
  return <section className="panel insight">
    <h2>WebSocket performance</h2>
    {notice}
    {data && (!data.length?<p>Waiting for hub samples…</p>:<>
      <div className="figures">
        <div>Connections<strong>{data.reduce((n,h)=>n+h.metrics.sockets,0)}</strong></div>
        <div>Reporting hubs<strong>{data.length}</strong></div>
        <div>Queued frames<strong>{data.reduce((n,h)=>n+h.metrics.queued,0)}</strong></div>
      </div>
      {data.map(({id,sampledAt,metrics:m})=><div key={id}>
        <div className="strip"><strong>{id} · {m.sockets} sockets</strong>{new Date(sampledAt).toLocaleTimeString()}</div>
        <p>{m.sends} live ball sends · {m.queued} frames queued</p>
        <p>{m.sends?'Mean '+m.meanMs.toFixed(1)+' ms · Peak '+m.maxMs+' ms':'No live sends this interval'}</p>
      </div>)}
      <p>Each hub reports every 5 seconds. Samples older than 15 seconds drop out. Times measure ball creation through server send, excluding network travel to fans.</p>
    </>)}
  </section>
}
