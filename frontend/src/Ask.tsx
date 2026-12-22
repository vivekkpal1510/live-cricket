import {useState, type FormEvent} from 'react'
import type {Viewer} from './Predictions'

export function Ask({session,signIn,live}:Viewer & {live:boolean}) {
  const [question,setQuestion] = useState('')
  const [busy,setBusy] = useState(false)
  const [answer,setAnswer] = useState('')
  const [error,setError] = useState('')
  async function submit(event:FormEvent) {
    event.preventDefault()
    if (!session || !live || busy || !question.trim()) return
    setBusy(true)
    setAnswer('')
    setError('')
    try {
      const res = await fetch('/api/matches/demo/ask',{
        method:'POST',signal:AbortSignal.timeout(8500),
        headers:{Authorization:'Bearer '+session.token,'Content-Type':'application/json'},
        body:JSON.stringify({question:question.trim()})
      })
      const data = await res.json()
      if (res.ok) setAnswer(data.answer)
      else if (res.status===401) signIn()
      else setError(data.error.message)
    } catch {
      setError('Could not load the answer. Try again.')
    } finally { setBusy(false) }
  }
  return <section className="panel ask">
    <h2>Ask about the match</h2>
    <p>Ask for a score, the best bowler or a win forecast. Try “How has the momentum changed?” for AI analysis. Open questions send your question and match facts to the AI provider. Keep personal details out.</p>
    {session ? <form onSubmit={submit}>
      <label htmlFor="question">Your question</label>
      <input id="question" placeholder="Who is the top scorer?" maxLength={500}
        value={question} disabled={busy} onChange={e=>{
          setQuestion(e.target.value)
          setAnswer('')
          setError('')
        }}/>
      <button disabled={busy || !live || !question.trim()}>{busy?'Checking…':'Get answer'}</button>
      {!live && <p>Waiting for the match to reconnect…</p>}
      {answer && <p role="status">{answer}</p>}
      {error && <p role="alert">{error}</p>}
    </form> : <button onClick={signIn}>Sign in to ask</button>}
  </section>
}
