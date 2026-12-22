import { Scoreboard } from './Scoreboard'
import { Account, type Session } from "./Account"
import { useEffect, useState, useRef } from 'react'

export function App() {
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
    <header><span><b aria-hidden="true">///</b> Live Cricket</span>
      <details ref={account}><summary>{session?.user.name ?? 'Account'}</summary>
        <Account key={authKey} onSession={s=>{
          setSession(s)
          if (s && account.current) {
            account.current.open = false
            document.querySelector<HTMLButtonElement>('nav button[aria-pressed="true"]')?.focus()
          }
        }} />
      </details>
    </header>
    <Scoreboard session={session} signIn={signIn} />
    <footer>
      <span role="status">{status}</span>
      <button onClick={check} disabled={status.startsWith('Checking')}>Recheck</button>
    </footer>
  </main>
}
