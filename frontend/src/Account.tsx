import { useState, type FormEvent } from 'react'

export type Session = {
  token: string
  user: { id: string; name: string; email: string; role: 'fan' | 'admin' }
}
type Simulation = { ball: { seq: number; totalRuns: number; totalWickets: number; overs: string } }

export function Account({onSession}:{onSession?:(s:Session|null)=>void}) {
  const [session, updateSession] = useState<Session | null>(null)
  function setSession(s:Session|null) {
    updateSession(s)
    onSession?.(s)
  }
  const [mode, setMode] = useState<'login' | 'signup' | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [result, setResult] = useState('')

  function show(next: typeof mode) {
    setMode(next)
    setError('')
    setResult('')
  }

  async function post<T>(path: string, options: RequestInit): Promise<T | undefined> {
    setBusy(true)
    setError('')
    setResult('')
    try {
      const response = await fetch(path, { method: 'POST', signal: AbortSignal.timeout(10000), ...options })
      const data = await response.json()
      if (response.ok) return data
      if (response.status === 401 && session) {
        setSession(null)
        show('login')
        setError('Session expired. Please sign in again.')
      } else {
        setError(data.error?.message ?? 'Request failed.')
      }
    } catch {
      setError('Could not confirm the request. Check your connection.')
    } finally {
      setBusy(false)
    }
  }

  async function authenticate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const signedIn = await post<Session>('/api/auth/' + mode, {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(Object.fromEntries(fields))
    })
    if (signedIn) {
      setSession(signedIn)
      show(null)
    }
  }

  async function simulate() {
    if (!session) return
    const delivery = await post<Simulation>('/api/matches/demo/simulate', {
      headers: { Authorization: 'Bearer ' + session.token }
    })
    if (delivery) {
      const b = delivery.ball
      setResult('Delivery ' + b.seq + ' · ' + b.totalRuns + '/' + b.totalWickets + ' in ' + b.overs + ' overs')
    }
  }

  const signup = mode === 'signup'
  return <div className="account">
    {session ? <>
      <div className="row">
        <strong>{session.user.name}</strong>
        <button className="secondary" disabled={busy} onClick={() => { setSession(null); show(null) }}>Sign out</button>
      </div>
      {session.user.role === 'admin' &&
        <button disabled={busy} onClick={simulate}>{busy ? 'Simulating…' : 'Simulate one delivery'}</button>}
      {result && <p role="status">{result}</p>}
    </> : mode ? <form onSubmit={authenticate}>
      <div className="row">
        <h2>{signup ? 'Create account' : 'Sign in'}</h2>
        <button type="button" className="secondary" disabled={busy} onClick={() => show(null)}>Cancel</button>
      </div>
      {signup && <label>Name<input required name="name" autoComplete="name" maxLength={60}/></label>}
      <label>Email<input required type="email" name="email" autoComplete="email" maxLength={254}/></label>
      <label>Password<input required type="password" name="password" minLength={8} maxLength={72}
        autoComplete={signup ? 'new-password' : 'current-password'}/></label>
      {signup && <p>Use at least 8 characters and at most 72 bytes.</p>}
      <button disabled={busy}>{busy ? 'Please wait…' : signup ? 'Create account' : 'Sign in'}</button>
    </form> : <div className="row">
      <button onClick={() => show('login')}>Sign in</button>
      <button className="secondary" onClick={() => show('signup')}>Create account</button>
    </div>}
    {error && <p role="alert">{error}</p>}
  </div>
}
