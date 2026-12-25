// @vitest-environment jsdom
import {cleanup, fireEvent, render, screen} from '@testing-library/react'
import {afterEach, expect, test, vi} from 'vitest'
import {Ask} from './Ask'
const session = {token:'test',user:{id:'a',name:'Fan',email:'fan@example.test',role:'fan' as const}}
afterEach(()=>{cleanup(); vi.unstubAllGlobals()})

test('requires sign-in and shows verified answers or a retryable error',async()=>{
  const signIn=vi.fn()
  const view=render(<Ask live session={null} signIn={signIn}/>)
  fireEvent.click(screen.getByText('Sign in to ask'))
  expect(signIn).toHaveBeenCalledOnce()
  view.rerender(<Ask live session={session} signIn={signIn}/>)
  const request=vi.fn().mockResolvedValueOnce(Response.json({answer:'Goa are 10/2.'}))
    .mockResolvedValueOnce(Response.json({error:{message:'Try later'}},{status:503}))
  vi.stubGlobal('fetch',request)
  fireEvent.change(screen.getByLabelText('Your question'),{target:{value:'Score?'}})
  fireEvent.click(screen.getByText('Get answer'))
  await screen.findByText('Goa are 10/2.')
  expect(request).toHaveBeenCalledWith('/api/matches/demo/ask',expect.objectContaining({body:'{"question":"Score?"}'}))
  fireEvent.click(screen.getByText('Get answer'))
  await screen.findByText('Try later')
  expect(screen.queryByText('Goa are 10/2.')).toBeNull()
})

test('suggestions populate an editable draft without sending a request',()=>{
  const request=vi.fn()
  vi.stubGlobal('fetch',request)
  render(<Ask live session={session} signIn={vi.fn()}/>)
  fireEvent.click(screen.getByRole('button',{name:'Who is likely to win?'}))
  const input=screen.getByLabelText('Your question') as HTMLInputElement
  expect(input.value).toBe('Who is likely to win?')
  fireEvent.change(input,{target:{value:'Who is winning?'}})
  expect(input.value).toBe('Who is winning?')
  expect(request).not.toHaveBeenCalled()
})
