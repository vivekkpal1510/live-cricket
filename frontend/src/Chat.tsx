import {useEffect, useLayoutEffect, useRef, useState, type FormEvent} from 'react'
import type {Viewer} from './Predictions'
import type {ChatMessage} from './live'

type Props = Viewer & {
  live:boolean
  visible:boolean
  messages?:ChatMessage[]
  approved?:(message:ChatMessage)=>void
  historyFailed?:boolean
}

export function Chat({session,signIn,live,visible,messages,approved,historyFailed}:Props) {
  const [draft,setDraft] = useState('')
  const [busy,setBusy] = useState(false)
  const [error,setError] = useState('')
  const [seconds,setSeconds] = useState(0)
  const list = useRef<HTMLDivElement>(null)
  const follow = useRef(true)
  const count = Array.from(draft).length

  useLayoutEffect(()=>{
    const el = list.current
    if (visible && el && follow.current) el.scrollTop = el.scrollHeight
  },[visible,messages])
  useEffect(()=>{
    if (!seconds) return
    const timer = window.setTimeout(()=>setSeconds(seconds-1),1000)
    return ()=>window.clearTimeout(timer)
  },[seconds])

  async function send(event:FormEvent) {
    event.preventDefault()
    if (!session || busy || seconds || !live || !draft.trim() || count>500) return
    setBusy(true)
    setError('')
    try {
      const response = await fetch('/api/matches/demo/chat',{
        method:'POST', signal:AbortSignal.timeout(8500),
        headers:{Authorization:'Bearer '+session.token,'Content-Type':'application/json'},
        body:JSON.stringify({text:draft.trim()})
      })
      const data = await response.json()
      if (response.ok) {
        approved?.(data.message)
        setDraft('')
      } else if (response.status === 401) signIn()
      else if (response.status === 429) setSeconds(Number(response.headers.get('Retry-After')) || 10)
      else setError(data.error.message)
    } catch {
      setError('Could not confirm delivery. Check the chat before retrying.')
    } finally { setBusy(false) }
  }

  return <section hidden={!visible} className="panel chat" aria-label="Fan chat">
    <h2>Fan chat</h2>
    {historyFailed && <p role="alert">History unavailable. <button onClick={()=>
      window.dispatchEvent(new Event('refresh-match'))}>Retry</button></p>}
    <div className="messages" role="log" aria-label="Approved messages" tabIndex={0} ref={list}
      onScroll={event=>{
        const el=event.currentTarget
        follow.current = el.scrollHeight-el.scrollTop-el.clientHeight<32
      }}>
      {!historyFailed && !messages?.length && <p>{messages ? 'Start the conversation.' : 'Loading chat…'}</p>}
      {messages?.map(m=><article key={m.id}>
        <strong>{m.name}{m.userId===session?.user.id && ' (you)'}</strong>
        <time dateTime={m.createdAt}>{new Date(m.createdAt).toLocaleTimeString([], {hour:'2-digit',minute:'2-digit'})}</time>
        <p>{m.text}</p>
      </article>)}
    </div>
    {!session ? <button onClick={signIn}>Sign in to chat</button> :
      <form onSubmit={send}>
        <label htmlFor="chat-draft">Message <span>{count}/500</span></label>
        <div className="composer">
          <textarea id="chat-draft" rows={2} value={draft} disabled={busy}
            placeholder="Share a thought about the match" onChange={e=>{setDraft(e.target.value);setError('')}}/>
          <button disabled={busy || !live || !!seconds || !draft.trim() || count>500}>Send</button>
        </div>
        {error && <p role="alert">{error}</p>}
        <p role="status">{busy ? 'Checking message…' : seconds ? 'Try again in '+seconds+'s.' :
          count>500 ? 'Shorten your message to 500 characters.' : live ? 'Messages are reviewed before posting.' : 'Waiting for a connection…'}</p>
      </form>}
  </section>
}
