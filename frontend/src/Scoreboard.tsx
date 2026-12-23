import {Voice} from './Voice'
import {History,Admin} from './Reports'
import {Insights} from './Insights'
import {Ask} from './Ask'
import {Chat} from './Chat'
import {useState} from 'react'
import { Predictions, Leaderboard, type Viewer } from './Predictions'
import { useLive } from './live'
import {Field} from './Field'
import {Badge,DeliveryLog,outcome} from './DeliveryLog'

type Props=Viewer & {page:string;setPage:(page:string)=>void}

export function Scoreboard({page,setPage,...viewer}:Props) {
  const admin=viewer.session?.user.role==='admin'
  const [pickRevision,changed]=useState(0)
  const {connection,summaries,match:m,balls,ranking,rankingError,messages,approved,chatError} = useLive()
  const [announce,setAnnounce]=useState(true)
  const [back,remember]=useState('Live')
  const history=page==='History'
  const newest=balls[0]?.gameId===m?.gameId && balls[0]?.innings===m?.innings?balls[0]:undefined
  const over=newest?balls.filter(b=>b.gameId===newest.gameId && b.innings===newest.innings &&
    b.over===newest.over).reverse():[]
  const empty=6-over.filter(b=>b.isLegal).length
  const live=connection==='Live'
  return <>
    <nav id="views" tabIndex={-1} aria-label="Match views">
      {['Live','Predict','Ranks','Chat','Ask'].map(label=>
        <button key={label} aria-pressed={page===label} onClick={()=>{setPage(label);window.scrollTo(0,0)}}>{label}</button>)}
    </nav>
    <div className={'match-layout '+(page==='Live'?'home':'inside')}>
      <section className="score" aria-label="Scoreboard">
        <button className="score-toggle" aria-expanded={history} aria-controls="ball-history"
          onClick={()=>{
            if(!history) remember(page)
            setPage(history?(back==='Admin'&&!admin?'Live':back):'History')
            window.scrollTo(0,0)
          }}>
          <span className="teams">{m?.battingTeam??'Goa'} vs {m?.bowlingTeam??'Delhi'}</span>
          <span role="status" className={'connection '+connection}>{connection}</span>
          <span className="scoreline">
            <strong aria-live={announce?'polite':'off'} aria-atomic="true">
              <span className="sr">{m?.battingTeam} </span>{m?.runs??0}<span aria-hidden="true">/</span>
              <span className="sr"> runs for </span>{m?.wickets??0}<span className="sr"> wickets</span>
            </strong>
            <span>{m?.overs??'0.0'} overs<br/>{m?.runRate.toFixed(2)??'0.00'} run rate</span>
          </span>
          <span className="game">Innings {m?.innings??1}{m?.target!=null?' · Need '+Math.max(0,m.target-m.runs)+' to win · Target '+m.target:''}</span>
          <span className="toggle-label">{history?'Close history':'Ball history'} <svg width="13" height="9" viewBox="0 0 13 9" aria-hidden="true"><path d="M1 1.5 6.5 7 12 1.5" fill="none" stroke="currentColor" strokeWidth="2"/></svg></span>
        </button>
      </section>
      {page==='Live' && <Field ball={newest}/>}
      <div className="content">
        <div id="ball-history" hidden={!history}>
          {history && m && <DeliveryLog key={m.gameId} game={m.gameId} balls={balls}/>}
        </div>
        {(page==='Scorecard'||page==='Trends') && m && <Insights key={m.gameId} seq={m.lastSeq} charts={page==='Trends'}/>}
        {page==='Admin' && admin && viewer.session && <Admin key={'admin-'+viewer.session.user.id} token={viewer.session.token}/>}
        <div hidden={page!=='Ask'}>
          <Ask {...viewer} live={connection==='Live'} key={viewer.session?.user.id ?? 'guest'}/>
        </div>
        <Chat {...viewer} visible={page==='Chat'} live={connection==='Live'} messages={messages}
          approved={approved} historyFailed={chatError} key={viewer.session?.user.id ?? 'guest'} />
        <div hidden={page!=='Predict'}>
          <Predictions onPick={()=>changed(n=>n+1)} {...viewer} match={m} live={connection==='Live'} />
        </div>
        {page==='Predict' && viewer.session && <History key={'picks-'+viewer.session.user.id}
          token={viewer.session.token} seq={(m?.lastSeq??0)+pickRevision}/>}
        {page==='Ranks' && <Leaderboard ranking={ranking?.gameId===m?.gameId ? ranking : undefined}
          failed={rankingError} userId={viewer.session?.user.id} />}
        <section hidden={page!=='Live'} className="feed" aria-label="Current delivery">
          <div className="current">
            {newest ? <>
              <h2>{outcome(newest)}{newest.isWicket?' · ':' to '}{newest.striker}</h2>
              <p>{newest.bowler} to {newest.striker}, ball {newest.over}.{newest.ball}</p>
            </> : <h2>{m?'Waiting for the first delivery…':'Loading the match…'}</h2>}
          </div>
          <div className="over" aria-label="This over" role="group"
            style={{gridTemplateColumns:'repeat('+Math.min(8,over.length+empty)+',1fr)'}}>
            {over.map(b=><Badge key={b.seq} ball={b}/>)}
            {Array.from({length:Math.max(0,empty)},(_,i)=><span className="empty" key={'slot'+i}/>)}
          </div>
          <Voice ball={newest} active={live}/>
          <label className="announcements"><input type="checkbox" checked={announce}
            onChange={event=>setAnnounce(event.target.checked)}/> Announce score changes</label>
          {summaries?.map((s,i)=><details className="recap" key={s.lastSeq} open={i===0}>
            <summary>Innings {s.innings} highlights <span>Game {s.gameId}</span></summary>
            <ul>{s.highlights.map((line,index)=><li key={index}>{line}</li>)}</ul>
          </details>)}
        </section>
      </div>
    </div>
  </>
}
