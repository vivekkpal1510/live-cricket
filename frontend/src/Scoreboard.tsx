import {Voice} from './Voice'
import {History,Admin} from './Reports'
import {Insights} from './Insights'
import {Ask} from './Ask'
import {Chat} from './Chat'
import {useState} from 'react'
import { Predictions, Leaderboard, type Viewer } from './Predictions'
import { useLive, type Ball } from './live'

function mark(b:Ball) {
  if (b.isWicket) return 'W'
  if (!b.isLegal) return b.extraType === 'wide' ? 'Wd' : 'Nb'
  return b.runs === 0 ? '•' : b.runs
}

function outcome(b:Ball) {
  if (!b.isLegal) return b.extraType === 'wide' ? 'Wide · +1' : 'No-ball · +1'
  if (b.isWicket) return 'Wicket'
  if (b.runs === 0) return 'Dot ball'
  return b.runs === 1 ? '1 run' : b.runs + ' runs'
}

function Badge({ball:b}:{ball:Ball}) {
  const tone = b.isWicket ? 'out' : !b.isLegal ? 'extra' : b.runs >= 4 ? 'boundary' : ''
  return <span className={'badge '+tone} role="img" aria-label={outcome(b)}>{mark(b)}</span>
}

export function Scoreboard(viewer:Viewer) {
  const [selected,setPage] = useState('Feed')
  const admin=viewer.session?.user.role==='admin'
  const page=selected==='Admin' && !admin ? 'Feed' : selected
  const [pickRevision,changed]=useState(0)
  const {connection,summaries,match:m,balls,ranking,rankingError,messages,approved,chatError} = useLive()
  const [paused,setPaused] = useState<Ball[]|null>(null)
  const [announce,setAnnounce] = useState(true)
  const displayed = paused ?? balls
  const newest = balls[0]
  const over = newest && balls.filter(b=>b.gameId === newest.gameId &&
    b.innings === newest.innings && b.over === newest.over).reverse()
  return <>
    <div className="match-layout">
    <div className="summary">
    <section className="score" aria-label="Scoreboard">
      <div className="scoreline">
        <span className="eyebrow">{m ? 'Game '+m.gameId+' · Innings '+m.innings : 'Goa vs Delhi'}</span>
        <span role="status" className={'connection '+connection}>{connection}</span>
      </div>
      {m && <>
        <h1>{m.battingTeam} <span>vs {m.bowlingTeam}</span></h1>
        <div className="scoreline">
          <strong aria-live={announce?'polite':'off'} aria-atomic="true">
            <span className="sr">{m.battingTeam} </span>{m.runs}<span aria-hidden="true">/</span>
            <span className="sr"> runs for </span>{m.wickets}<span className="sr"> wickets</span>
          </strong>
          <div><small>Overs</small>{m.overs}</div>
          <div><small>Run rate</small>{m.runRate.toFixed(2)}</div>
        </div>
        {m.target !== null && <p className="target">Target {m.target} · {Math.max(0,m.target-m.runs)} to win</p>}
      </>}
    </section>
    {over && newest.gameId === m?.gameId && newest.innings === m.innings &&
      <div className="over"><span>Over {newest.over}</span>
        {over.map(b=><Badge key={b.seq} ball={b}/>)}
        <strong>{over.reduce((sum,b)=>sum+b.runs+b.extras,0)} runs</strong>
      </div>}
    <label className="announcements"><input type="checkbox" checked={announce}
      onChange={event=>setAnnounce(event.target.checked)}/> Announce score changes</label>
    </div>
    <div className="content">
    <nav id="views" tabIndex={-1} aria-label="Match views">
      {['Feed','Scorecard','Trends','Predictions','Leaderboard','Chat','Ask',...(admin?['Admin']:[])].map(label=>
        <button key={label} aria-pressed={page===label} onClick={()=>setPage(label)}>{label}</button>)}
    </nav>
    {(page==='Scorecard'||page==='Trends') && m && <Insights key={m.gameId} seq={m.lastSeq} charts={page==='Trends'}/>}
    {page==='Admin' && admin && viewer.session && <Admin key={'admin-'+viewer.session.user.id} token={viewer.session.token}/>}
    <div hidden={page!=='Ask'}>
      <Ask {...viewer} live={connection==='Live'} key={viewer.session?.user.id ?? 'guest'}/>
    </div>
    <Chat {...viewer} visible={page==='Chat'} live={connection==='Live'} messages={messages}
      approved={approved} historyFailed={chatError} key={viewer.session?.user.id ?? 'guest'} />
    <div hidden={page!=='Predictions'}>
      <Predictions onPick={()=>changed(n=>n+1)} {...viewer} match={m} live={connection==='Live'} />
    </div>
    {page==='Predictions' && viewer.session && <History key={'picks-'+viewer.session.user.id}
      token={viewer.session.token} seq={(m?.lastSeq??0)+pickRevision}/>}
    {page==='Leaderboard' && <Leaderboard ranking={ranking?.gameId===m?.gameId ? ranking : undefined}
      failed={rankingError} userId={viewer.session?.user.id} />}
    <section hidden={page!=='Feed'} className="feed" aria-label="Ball-by-ball feed">
      <Voice ball={newest} active={!paused && connection==='Live'}/>
      {summaries?.map((s,i)=><details className="recap" key={s.lastSeq} open={i===0}>
        <summary>Innings {s.innings} highlights <span>Game {s.gameId}</span></summary>
        <ul>{s.highlights.map((line,index)=><li key={index}>{line}</li>)}</ul>
      </details>)}
      <div className="feed-title"><h2>Ball by ball</h2>
        <button className="secondary" disabled={!balls.length} onClick={()=>setPaused(paused ? null : balls)}>
          {paused?'Resume feed':'Pause feed'}</button></div>
      {paused && <p role="status">Feed paused. The score is still live.</p>}
      {!balls.length && <p>{m ? 'Waiting for the first delivery…' : 'Loading the match…'}</p>}
      <ol>{displayed.map((b,i)=>{
        const newer = displayed[i-1]
        return <li key={b.seq}>
          {newer && (newer.innings !== b.innings || newer.gameId !== b.gameId) &&
            <h3>Game {b.gameId} · Innings {b.innings}</h3>}
          <div className="delivery">
            <span className="slot">{b.over}.{b.ball}</span>
            <Badge ball={b}/>
            <div>{b.bowler} to {b.striker}<small>{outcome(b)}</small>
              <small className={b.commentary?'line':'waiting'}>{b.commentary ?? 'Commentary pending…'}</small></div>
            <strong>{b.totalRuns}/{b.totalWickets}</strong>
          </div>
        </li>
      })}</ol>
    </section>
    </div>
    </div>
  </>
}
