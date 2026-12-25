import {Icon} from './MatchArt'
import { Scoreboard } from './Scoreboard'
import { Account, type Session } from "./Account"
import { useEffect, useState, useRef } from 'react'

export function App() {
  const [page,setPage]=useState('Live')
  const [session, setSession] = useState<Session|null>(null)
  const [authKey,resetAccount] = useState(0)
  const account = useRef<HTMLDetailsElement>(null)
  function signIn() {
    setSession(null)
    resetAccount(key=>key+1)
    if (account.current) {
      account.current.open = true
      account.current.querySelector('summary')?.focus()
    }
  }
  const [status, setStatus] = useState('Checking connection…')

  async function check() {
    setStatus('Checking connection…')
    try {
      const response = await fetch('/api/health', { signal: AbortSignal.timeout(5000) })
      if (!response.ok || (await response.json()).status !== 'ok') throw Error()
      setStatus('Server connected')
    } catch {
      setStatus('Server unavailable')
    }
  }

  useEffect(() => { void check() }, [])

  return <main>
    <a className="skip" href="#views">Skip to match views</a>
    <header>
      <button className="brand" onClick={()=>setPage('Live')} aria-label="Live Cricket home">
        <svg viewBox="0 0 42 36" width="42" height="36" aria-hidden="true">
          <g stroke="currentColor" strokeWidth="3" strokeLinecap="round"><path d="M6 11h9M2 18h11M6 25h9"/></g>
          <circle cx="25" cy="18" r="16" fill="currentColor"/>
          <path d="M14 7Q21 22 35 30M17 5Q24 19 38 27" stroke="white" strokeWidth="1.6" fill="none"/>
        </svg>
        <span>Live <b>Cricket</b></span>
      </button>
      <nav id="views" tabIndex={-1} aria-label="Match views">
        {(['Live','Predict','Ranks','Chat','Ask'] as const).map(label=>
          <button key={label} aria-pressed={page===label} onClick={()=>{setPage(label);window.scrollTo(0,0)}}>
            <Icon name={label}/>{label}
          </button>)}
      </nav>
      <details ref={account}><summary><Icon name="Account"/><span>{session?.user.name ?? 'Account'}</span></summary>
        <Account key={authKey} onSession={s=>{
          setSession(s)
          if (!s && page==='Admin') setPage('Live')
          if (s && account.current) {
            account.current.open = false
            document.querySelector<HTMLButtonElement>('nav button[aria-pressed="true"]')?.focus()
          }
        }} />
      </details>
    </header>
    <Scoreboard page={page} setPage={setPage} session={session} signIn={signIn} />
    <footer data-connected={status==="Server connected"}>
      <span role="status">{status}</span>
      <button onClick={check} disabled={status.startsWith('Checking')}>Recheck</button>
    </footer>
  </main>
}
