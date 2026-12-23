import {useState} from 'react'
import type {Session} from './Account'
import type {Match,Ranking} from './live'

export type Viewer = {session:Session|null; signIn:()=>void}
const refresh = () => window.dispatchEvent(new Event('refresh-match'))

export function Predictions({session,signIn,match,live,onPick}:Viewer & {onPick?:()=>void;match?:Match;live:boolean}) {
  const [pending,setPending] = useState(false)
  const [receipt,setReceipt] = useState<{key:string;bucket:string}|null>(null)
  const [message,setMessage] = useState('')
  const window = match?.nextPrediction
  const key = [session?.user.id,match?.gameId,window?.innings,window?.over].join('/')
  const accepted = receipt?.key === key ? receipt.bucket : undefined

  async function choose(bucket:string) {
    if (!session) return signIn()
    if (!window || pending || accepted || !live) return
    setPending(true)
    setMessage('')
    try {
      const response = await fetch('/api/matches/demo/predictions',{
        method:'POST',signal:AbortSignal.timeout(8000),
        headers:{Authorization:'Bearer '+session.token,'Content-Type':'application/json'},
        body:JSON.stringify({...window,bucket})
      })
      const data = await response.json()
      if (response.ok) {
        setReceipt({key,bucket:data.prediction.bucket})
        onPick?.()
      } else if (response.status === 401) {
        setMessage('Sign in again to predict.')
        signIn()
      } else {
        setMessage(data.error.message)
        if (response.status === 409) {
          if (data.error.code === 'DUPLICATE_PREDICTION') setReceipt({key,bucket:'submitted'})
          refresh()
        }
      }
    } catch {
      setMessage('Could not confirm your prediction. Check your connection.')
    } finally { setPending(false) }
  }

  return <section className="panel">
    <h2>Predict the over</h2>
    {!match ? <p>Loading the match…</p> : !window ? <p>Predictions are closed for this innings.</p> : <>
      <p>Innings {window.innings} · Over {window.over} · Total runs including extras</p>
      <div className="choices">
        {['0-5','6-10','11+'].map(bucket=>
          <button key={bucket} disabled={!live || pending || !!accepted} aria-pressed={accepted===bucket}
            onClick={()=>choose(bucket)}>{bucket.replace('-','–')}</button>)}
      </div>
      <p role="status">{accepted ? accepted==='submitted' ? 'Already submitted for this over.' :
        'Accepted · '+accepted+' runs' : pending ? 'Submitting…' : !live ? 'Waiting for a live connection…' :
        message || (session ? 'Locks on the first delivery, even a wide.' : 'Sign in to submit a prediction.')}</p>
    </>}
    <div className="rules">Exact range <strong>10 pts</strong> · One range away <strong>3 pts</strong> · Two away <strong>0 pts</strong></div>
  </section>
}

export function Leaderboard({ranking,failed,userId}:{ranking?:Ranking;failed?:boolean;userId?:string}) {
  return <section className="panel">
    <h2>Leaderboard</h2>
    {failed && <p role="alert">Rankings unavailable. <button onClick={refresh}>Retry</button></p>}
    {!ranking ? !failed && <p>Loading rankings…</p> : !ranking.leaderboard.length ?
      <p>Results appear after the first predicted over closes.</p> :
      <table><thead><tr><th>Rank</th><th>Fan</th><th>Points</th></tr></thead>
        <tbody>{ranking.leaderboard.map(row=>
          <tr key={row.userId} className={row.userId===userId ? 'mine' : ''}>
            <td>{row.rank}</td><td>{row.name}{row.userId===userId && ' (you)'}</td><td>{row.points}</td>
          </tr>)}</tbody>
      </table>}
  </section>
}
