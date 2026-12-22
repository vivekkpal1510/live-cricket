// @vitest-environment jsdom
import {cleanup, fireEvent, render, screen} from '@testing-library/react'
import {afterEach, expect, test, vi} from 'vitest'
import {Chat} from './Chat'
import {mergeChat} from './live'

const message = {id:'1',matchId:'demo',userId:'a',name:'Fan',text:'<b>Shot!</b>',createdAt:'2026-01-01T00:00:00Z'}
const session = {token:'test',user:{id:'a',name:'Fan',email:'fan@example.test',role:'fan' as const}}
afterEach(()=>{cleanup(); vi.unstubAllGlobals()})

test('duplicates from history, POST and socket render once as plain text',()=>{
  const messages = mergeChat([message],[{...message,id:'2',text:'Second'},message,message])
  expect(messages.map(m=>m.id)).toEqual(['1','2'])
  const signIn = vi.fn()
  render(<Chat live visible messages={messages} session={null} signIn={signIn}/>)
  expect(screen.getByText(message.text).querySelector('b')).toBeNull()
  fireEvent.click(screen.getByText('Sign in to chat'))
  expect(signIn).toHaveBeenCalledOnce()
})

test('waits for approval before adding a message',async()=>{
  const approved = vi.fn()
  const request = vi.fn().mockResolvedValue(Response.json({message}))
  vi.stubGlobal('fetch',request)
  render(<Chat live visible messages={[]} session={session} signIn={vi.fn()} approved={approved}/>)
  const draft=screen.getByRole('textbox')
  fireEvent.change(draft,{target:{value:message.text}})
  fireEvent.click(screen.getByText('Send'))
  expect(approved).not.toHaveBeenCalled()
  await screen.findByText('Messages are reviewed before posting.')
  expect(approved).toHaveBeenCalledWith(message)
  expect(request.mock.calls[0][1].headers.Authorization).toBe('Bearer test')
  expect((draft as HTMLTextAreaElement).value).toBe('')
})

test.each([[422,'Please rephrase'],[503,'Moderation unavailable'],[429,'Try again in 7s.']])(
  'keeps the draft and shows a %i response',async(status,text)=>{
    vi.stubGlobal('fetch',vi.fn().mockResolvedValue(Response.json({error:{message:text}},
      {status,headers:{'Retry-After':'7'}})))
    const approved=vi.fn()
    render(<Chat live visible session={session} signIn={vi.fn()} approved={approved}/>)
    const draft=screen.getByRole('textbox')
    fireEvent.change(draft,{target:{value:'draft'}})
    fireEvent.click(screen.getByText('Send'))
    await screen.findByText(text)
    expect(approved).not.toHaveBeenCalled()
    expect((draft as HTMLTextAreaElement).value).toBe('draft')
  })
