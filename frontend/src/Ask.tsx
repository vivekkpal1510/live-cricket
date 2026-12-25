import {useState, type FormEvent} from 'react'
import type {Viewer} from './Predictions'

export function Ask({session,signIn,live}:Viewer & {live:boolean}) {
  const [question,setQuestion] = useState('')
  const [busy,setBusy] = useState(false)
  const [answer,setAnswer] = useState('')
  const [error,setError] = useState('')
  function edit(text:string) {
    setQuestion(text)
    setAnswer('')
    setError('')
  }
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
    <p>Ask about the score, players or momentum. Open questions go to the AI provider with match facts. Leave out personal details.</p>
    {session ? <form onSubmit={submit}>
      <div className="suggestions" role="group" aria-label="Suggested questions">
        {['Who is the best bowler?', 'Who is likely to win?', 'Who is the top scorer?'].map(text=>
          <button key={text} type="button" disabled={busy} onClick={()=>edit(text)}>{text}</button>)}
      </div>
      <label htmlFor="question">Your question</label>
      <input id="question" placeholder="How has the momentum changed?" maxLength={500}
        value={question} disabled={busy} onChange={e=>edit(e.target.value)}/>
      <button disabled={busy || !live || !question.trim()}>{busy?'Checking…':'Get answer'}</button>
      {!live && <p>Waiting for the match to reconnect…</p>}
      {answer && <p role="status">{answer}</p>}
      {error && <p role="alert">{error}</p>}
    </form> : <button onClick={signIn}>Sign in to ask</button>}
  </section>
}
