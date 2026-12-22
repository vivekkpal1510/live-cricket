// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { Account } from './Account'

afterEach(() => { cleanup(); vi.unstubAllGlobals() })

function click(name: string) {
  fireEvent.click(screen.getByRole('button', {name}))
}

function fill(label: string, value: string) {
  fireEvent.change(screen.getByLabelText(label), {target:{value}})
}

function credentials() {
  fill('Email', 'fan@example.test')
  fill('Password', 'example-only')
}

test('signup sends only fan fields, handles duplicate email and signs out', async () => {
  const request = vi.fn()
    .mockResolvedValueOnce(Response.json({error:{message:'Already registered'}},{status:409}))
    .mockResolvedValueOnce(Response.json({token:'test',user:{name:'Vivek',role:'fan'}}))
  vi.stubGlobal('fetch',request)
  render(<Account/>)
  click('Create account')
  fill('Name','Vivek')
  credentials()
  click('Create account')
  await screen.findByText('Already registered')
  expect(request.mock.calls[0][0]).toBe('/api/auth/signup')
  expect(JSON.parse(request.mock.calls[0][1].body)).toEqual({
    email:'fan@example.test',password:'example-only',name:'Vivek'
  })
  fill('Email','new@example.test')
  click('Create account')
  await screen.findByText('Vivek')
  expect(screen.queryByText('Simulate one delivery')).toBeNull()
  click('Sign out')
  expect(screen.queryByText('Vivek')).toBeNull()
})

test('admin uses bearer header and returns to login on expired session', async () => {
  const request = vi.fn()
    .mockResolvedValueOnce(Response.json({token:'test',user:{name:'Admin',role:'admin'}}))
    .mockResolvedValueOnce(Response.json({ball:{seq:31,totalRuns:42,totalWickets:1,overs:'5.1'}}))
    .mockResolvedValueOnce(Response.json({error:{message:'Expired'}},{status:401}))
  vi.stubGlobal('fetch',request)
  render(<Account/>)
  click('Sign in')
  credentials()
  click('Sign in')
  await screen.findByText('Admin')
  expect(request.mock.calls[0][0]).toBe('/api/auth/login')
  click('Simulate one delivery')
  await screen.findByText('Delivery 31 · 42/1 in 5.1 overs')
  expect(request.mock.calls[1][1].headers.Authorization).toBe('Bearer test')
  click('Simulate one delivery')
  await screen.findByText('Session expired. Please sign in again.')
  expect(screen.queryByText('Simulate one delivery')).toBeNull()
})
