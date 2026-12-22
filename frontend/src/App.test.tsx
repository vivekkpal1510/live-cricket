// @vitest-environment jsdom
import { render, screen, fireEvent } from '@testing-library/react'
import { expect, test, vi } from 'vitest'
import { App } from './App'

test('shows a failed health check and recovers on retry', async () => {
  const health = vi.fn().mockRejectedValueOnce(Error()).mockResolvedValueOnce(Response.json({status:'ok'}))
  const request = vi.fn((url:string) => url === '/api/health' ? health() : Promise.reject(Error()))
  vi.stubGlobal('fetch', request)
  render(<App />)
  await screen.findByText('Server unavailable')
  expect(request).toHaveBeenCalledWith('/api/health', expect.anything())
  fireEvent.click(screen.getByRole('button', {name:'Recheck'}))
  await screen.findByText('Server connected')
  expect(health).toHaveBeenCalledTimes(2)
  vi.unstubAllGlobals()
})
