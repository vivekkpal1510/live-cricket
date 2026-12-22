// @vitest-environment jsdom
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { Predictions,Leaderboard } from './Predictions'
import type { Session } from './Account'
import type { Match } from './live'

const session:Session = {token:'test',user:{id:'a',name:'Fan',role:'fan',email:'a@example.test'}}
const match = {gameId:1,nextPrediction:{innings:1,over:2}} as Match
afterEach(()=>{ cleanup(); vi.unstubAllGlobals() })

test('public viewing prompts sign-in and acceptance locks repeat clicks until the next window',async()=>{
  const signIn = vi.fn()
  const request = vi.fn().mockResolvedValue(Response.json({prediction:{bucket:'6-10'}}))
  vi.stubGlobal('fetch',request)
  const {rerender} = render(<Predictions live match={match} session={null} signIn={signIn}/>)
  const button=screen.getByText('6–10') as HTMLButtonElement
  fireEvent.click(button)
  expect(signIn).toHaveBeenCalledOnce()
  expect(request).not.toHaveBeenCalled()
  rerender(<Predictions live match={match} session={session} signIn={signIn}/>)
  fireEvent.click(button)
  fireEvent.click(button)
  await screen.findByText('Accepted · 6-10 runs')
  expect(button.disabled).toBe(true)
  expect(request).toHaveBeenCalledOnce()
  expect(JSON.parse(request.mock.calls[0][1].body)).toEqual({innings:1,over:2,bucket:'6-10'})
  rerender(<Predictions live match={{...match,nextPrediction:{innings:1,over:3}}} session={session} signIn={signIn}/>)
  expect(button.disabled).toBe(false)
})

test('conflict triggers a snapshot refresh',async()=>{
  const refreshed = vi.fn()
  window.addEventListener('refresh-match',refreshed,{once:true})
  vi.stubGlobal('fetch',vi.fn().mockResolvedValue(Response.json({error:{code:'OVER_LOCKED',message:'Locked'}},{status:409})))
  render(<Predictions live match={match} session={session} signIn={()=>{}}/>)
  fireEvent.click(screen.getByText('11+'))
  await screen.findByText('Locked')
  expect(refreshed).toHaveBeenCalledOnce()
})

test('ranks highlight the current fan and display zero points',()=>{
  render(<Leaderboard ranking={{gameId:1,leaderboard:[{userId:'a',name:'Fan',rank:1,points:0}]}} userId="a"/>)
  expect(screen.getByText('Fan (you)')).toBeTruthy()
  expect(screen.getByText('0')).toBeTruthy()
})
