import { QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiConnectionStatus } from './ApiConnectionStatus'
import { RealtimeConnectionStatus } from './RealtimeConnectionStatus'
import { NetScopeEventsProvider } from '../../lib/events/NetScopeEventsProvider'
import { queryKeys } from '../../lib/api/queries'
import { MockEventSource } from '../../test/eventSourceMock'
import { createTestQueryClient, makeSystem } from '../../test/fixtures'

beforeEach(() => {
  MockEventSource.install()
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  MockEventSource.reset()
})

function renderStatuses(withProvider = true) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  const content = (
    <>
      <RealtimeConnectionStatus />
      <ApiConnectionStatus />
    </>
  )
  render(
    <QueryClientProvider client={client}>
      {withProvider ? <NetScopeEventsProvider coalesceMs={10}>{content}</NetScopeEventsProvider> : content}
    </QueryClientProvider>,
  )
}

function apiStatus() {
  const status = screen.getByText('API connected').closest('[role="status"]')
  if (!status) throw new Error('API status element not found')
  return status
}

describe('RealtimeConnectionStatus', () => {
  it('shows accessible Connecting, Connected, Reconnecting, and Disconnected states', () => {
    renderStatuses()
    const source = MockEventSource.instances[0]

    expect(screen.getByText('Connecting')).toBeInTheDocument()
    expect(screen.getByRole('status', { name: 'Live updates: Connecting' }))
      .toHaveAttribute('data-realtime-state', 'connecting')

    act(() => source.open())
    expect(screen.getByRole('status', { name: 'Live updates: Connected' }))
      .toHaveClass('is-connected')
    expect(screen.getByText('Connected')).toBeInTheDocument()

    act(() => source.fail(MockEventSource.CONNECTING))
    expect(screen.getByRole('status', { name: 'Live updates: Reconnecting' }))
      .toHaveClass('is-reconnecting')
    expect(screen.getByText('Reconnecting')).toBeInTheDocument()

    act(() => source.open())
    expect(screen.getByRole('status', { name: 'Live updates: Connected' }))
      .toHaveClass('is-connected')

    act(() => source.fail(MockEventSource.CLOSED))
    expect(screen.getByRole('status', { name: 'Live updates: Disconnected' }))
      .toHaveClass('is-disconnected')
    expect(screen.getByText('Disconnected')).toBeInTheDocument()
  })

  it('keeps live-stream status separate from REST API connectivity', () => {
    renderStatuses()
    const source = MockEventSource.instances[0]

    expect(apiStatus()).toHaveClass('api-status')
    expect(screen.getByRole('status', { name: 'Live updates: Connecting' })).toHaveClass('realtime-status')

    act(() => source.fail(MockEventSource.CLOSED))
    expect(screen.getByRole('status', { name: 'Live updates: Disconnected' })).toBeInTheDocument()
    expect(apiStatus()).toHaveTextContent('API connected')
    expect(screen.queryByText('API unavailable')).not.toBeInTheDocument()
  })

  it('renders a safe Disconnected fallback when the layout is mounted without an events provider', () => {
    renderStatuses(false)
    expect(screen.getByRole('status', { name: 'Live updates: Disconnected' })).toBeInTheDocument()
    expect(apiStatus()).toHaveTextContent('API connected')
    expect(MockEventSource.instances).toHaveLength(0)
  })
})
