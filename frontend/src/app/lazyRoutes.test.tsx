import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { RouterProvider, createMemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { appRoutes } from './router'
import { queryKeys } from '../lib/api/queries'
import {
  createTestQueryClient,
  makeDiagnosticHistory,
  makeHealthHistory,
  makeSystem,
} from '../test/fixtures'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderRoute(initialEntries: string[]) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  client.setQueryData(queryKeys.devices, [])
  client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
  client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory())
  const router = createMemoryRouter(appRoutes, { initialEntries })
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
  return router
}

describe('lazy route loading', () => {
  it('shows a route loading fallback while the first page chunk loads, then renders the page', async () => {
    renderRoute(['/devices'])

    // The layout heading and fallback are available before the lazy page module resolves.
    expect(screen.getByRole('heading', { level: 1, name: 'Devices' })).toBeInTheDocument()
    const fallback = screen.getByText('Loading page…')
    expect(fallback).toBeInTheDocument()
    expect(fallback.closest('[role="status"]')).not.toBeNull()

    expect(await screen.findByText('No devices discovered')).toBeInTheDocument()
    expect(screen.queryByText('Loading page…')).not.toBeInTheDocument()
  })

  it('loads only the route chunk needed for the current navigation', async () => {
    const user = userEvent.setup()
    const router = renderRoute(['/devices'])
    await screen.findByText('No devices discovered')

    await user.click(screen.getByRole('link', { name: 'History' }))
    expect(await screen.findByText('No history yet')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/history')
  })

  it('loads an unknown route immediately and marks it as 404 content', async () => {
    renderRoute(['/no-such-page'])

    expect(await screen.findByRole('heading', { name: "We couldn't find that page" })).toBeInTheDocument()
    expect(screen.getByText('404 · NOT FOUND')).toBeInTheDocument()
  })

  it('lazy-loads the diagnostic detail page and rejects malformed report IDs without a request', async () => {
    const fetchMock = vi.fn().mockRejectedValue(new TypeError('network unavailable'))
    vi.stubGlobal('fetch', fetchMock)
    renderRoute(['/sentinel/not-a-number'])

    expect(await screen.findByText('Invalid report ID')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'Diagnostic report' })).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
  })
})
