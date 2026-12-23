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
        <svg viewBox="0 0 32 32" width="28" height="28" aria-hidden="true"><circle cx="16" cy="16" r="15" fill="#227440"/>
          <path d="M5 6Q13 19 26 27M8 4Q17 18 28 24" stroke="white" strokeWidth="1.6" fill="none"/></svg>
        <span>Live Cricket</span>
      </button>
      {['Scorecard','Trends',...(session?.user.role==='admin'?['Admin']:[])].map(label=>
        <button key={label} aria-pressed={page===label} onClick={()=>setPage(label)}>{label}</button>)}
      <details ref={account}><summary>{session?.user.name ?? 'Account'}</summary>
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
    <footer>
      <span role="status">{status}</span>
      <button onClick={check} disabled={status.startsWith('Checking')}>Recheck</button>
    </footer>
  </main>
}
