import { QueryClientProvider, useQuery, type QueryClient } from '@tanstack/react-query'
import { act, cleanup, render, screen, waitFor } from '@testing-library/react'
import { StrictMode, type ReactNode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiBaseUrl } from '../api/client'
import {
  diagnosticHistoryQuery,
  diagnosticQuery,
  diagnosticsQuery,
  devicesQuery,
  healthQuery,
  queryKeys,
} from '../api/queries'
import {
  NetScopeEventsProvider,
  useNetScopeEvents,
} from './NetScopeEventsProvider'
import { MockEventSource } from '../../test/eventSourceMock'
import {
  makeDeviceStatusEnvelope,
  makeResyncEnvelope,
  makeSentinelReportEnvelope,
} from '../../test/events'
import {
  createTestQueryClient,
  makeDiagnosticHistory,
  makeDevice,
  makeHealth,
  makeReport,
} from '../../test/fixtures'

beforeEach(() => {
  MockEventSource.install()
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.unstubAllGlobals()
  MockEventSource.reset()
})

function StatusProbe() {
  const { connectionState, streamUrl } = useNetScopeEvents()
  return (
    <div data-testid="connection-state" data-stream-url={streamUrl}>
      {connectionState}
    </div>
  )
}

function DevicesProbe() {
  const devices = useQuery(devicesQuery())
  return <div data-testid="device-status">{devices.data?.[0]?.monitoringStatus ?? 'loading'}</div>
}

function ResourcesProbe() {
  const devices = useQuery(devicesQuery())
  const health = useQuery(healthQuery())
  return (
    <>
      <div data-testid="device-status">{devices.data?.[0]?.monitoringStatus ?? 'loading'}</div>
      <div data-testid="health-status">{health.data?.overallStatus ?? 'loading'}</div>
    </>
  )
}

function renderEvents(options: {
  client?: QueryClient
  coalesceMs?: number
  strict?: boolean
  children?: ReactNode
} = {}) {
  const client = options.client ?? createTestQueryClient()
  const tree = (
    <QueryClientProvider client={client}>
      <NetScopeEventsProvider coalesceMs={options.coalesceMs ?? 10}>
        {options.children ?? <StatusProbe />}
      </NetScopeEventsProvider>
    </QueryClientProvider>
  )
  const result = render(options.strict ? <StrictMode>{tree}</StrictMode> : tree)
  return { client, ...result }
}

async function openAndFlushConnect(source: MockEventSource): Promise<void> {
  act(() => source.open())
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 25))
  })
}

function jsonResponse(body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('NetScopeEventsProvider connection lifecycle', () => {
  it('creates exactly one shared EventSource for the mounted app and registers all listeners once', () => {
    renderEvents({
      children: (
        <>
          <StatusProbe />
          <StatusProbe />
        </>
      ),
    })

    expect(MockEventSource.instances).toHaveLength(1)
    const source = MockEventSource.instances[0]
    expect(source.url).toBe(`${apiBaseUrl}/events`)
    expect(source.url).toBe('/api/v1/events')
    expect(source.listenerCount('open')).toBe(1)
    expect(source.listenerCount('error')).toBe(1)
    expect(source.listenerCount('device.status.changed')).toBe(1)
    expect(source.listenerCount('sentinel.report.published')).toBe(1)
    expect(source.listenerCount('resync.required')).toBe(1)

    for (const state of screen.getAllByTestId('connection-state')) {
      expect(state).toHaveTextContent('connecting')
      expect(state).toHaveAttribute('data-stream-url', '/api/v1/events')
    }

    act(() => source.open())
    for (const state of screen.getAllByTestId('connection-state')) {
      expect(state).toHaveTextContent('connected')
    }
  })

  it('removes every listener, closes the connection, and cancels pending work on unmount', async () => {
    const client = createTestQueryClient()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { unmount } = renderEvents({ client })
    const source = MockEventSource.instances[0]
    await openAndFlushConnect(source)
    invalidate.mockClear()

    act(() => {
      source.emit('device.status.changed', makeDeviceStatusEnvelope())
    })
    unmount()

    expect(source.closed).toBe(true)
    expect(source.readyState).toBe(MockEventSource.CLOSED)
    expect(source.listenerCount()).toBe(0)
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 25))
    })
    expect(invalidate).not.toHaveBeenCalled()
    expect(() => source.emit('device.status.changed', makeDeviceStatusEnvelope())).not.toThrow()
    expect(MockEventSource.instances).toHaveLength(1)
  })

  it('is StrictMode-safe: the discarded connection is cleaned up and only the live one drives updates', async () => {
    const client = createTestQueryClient()
    renderEvents({ client, strict: true })

    expect(MockEventSource.instances).toHaveLength(2)
    const [discarded, live] = MockEventSource.instances
    expect(discarded.closed).toBe(true)
    expect(discarded.readyState).toBe(MockEventSource.CLOSED)
    expect(discarded.listenerCount()).toBe(0)
    expect(live.closed).toBe(false)
    expect(live.listenerCount('device.status.changed')).toBe(1)
    expect(live.listenerCount('open')).toBe(1)

    const invalidate = vi.spyOn(client, 'invalidateQueries')
    await openAndFlushConnect(live)
    expect(invalidate.mock.calls.length).toBeGreaterThanOrEqual(3)
    expect(screen.getByTestId('connection-state')).toHaveTextContent('connected')
    invalidate.mockClear()

    act(() => discarded.emit('device.status.changed', makeDeviceStatusEnvelope()))
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 25))
    })
    expect(invalidate).not.toHaveBeenCalled()

    act(() => live.emit('device.status.changed', makeDeviceStatusEnvelope()))
    await waitFor(() => {
      expect(invalidate).toHaveBeenCalledWith(
        expect.objectContaining({ queryKey: queryKeys.devices }),
        { cancelRefetch: false },
      )
    })
  })
})

describe('NetScopeEventsProvider query invalidation', () => {
  it('coalesces a burst of device status events into one device invalidation and keeps separate bursts bounded', async () => {
    const client = createTestQueryClient()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    renderEvents({ client })
    const source = MockEventSource.instances[0]
    await openAndFlushConnect(source)
    invalidate.mockClear()

    act(() => {
      for (let index = 0; index < 6; index += 1) {
        source.emit('device.status.changed', makeDeviceStatusEnvelope({ consecutiveFailures: index + 1 }))
      }
    })
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(1))
    expect(invalidate).toHaveBeenCalledWith(
      { queryKey: queryKeys.devices, refetchType: 'active' },
      { cancelRefetch: false },
    )
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 30))
    })
    expect(invalidate).toHaveBeenCalledTimes(1)

    act(() => {
      source.emit('device.status.changed', makeDeviceStatusEnvelope())
    })
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(2))
  })

  it('coalesces device and Sentinel bursts together and leaves diagnostic detail queries untouched', async () => {
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.diagnostics, makeReport())
    client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory())
    client.setQueryData(queryKeys.diagnosticHistory(50), makeDiagnosticHistory({ limit: 50 }))
    client.setQueryData(queryKeys.diagnostic(31), makeReport({ reportId: 31 }))
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    renderEvents({ client })
    const source = MockEventSource.instances[0]
    await openAndFlushConnect(source)
    invalidate.mockClear()

    act(() => {
      for (let index = 0; index < 4; index += 1) {
        source.emit('sentinel.report.published', makeSentinelReportEnvelope({ reportId: 32 + index }))
      }
      source.emit('device.status.changed', makeDeviceStatusEnvelope())
    })
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(3))

    const calls = invalidate.mock.calls.map(([filters]) => filters)
    expect(calls).toContainEqual({ queryKey: queryKeys.devices, refetchType: 'active' })
    expect(calls).toContainEqual({ queryKey: queryKeys.diagnostics, exact: true, refetchType: 'active' })
    expect(calls).toContainEqual({ queryKey: queryKeys.diagnosticHistoryRoot, refetchType: 'active' })
    for (const [, invalidateOptions] of invalidate.mock.calls) {
      expect(invalidateOptions).toEqual({ cancelRefetch: false })
    }
    expect(calls.some((filters) => JSON.stringify(filters?.queryKey ?? []).includes('detail'))).toBe(false)

    expect(client.getQueryState(queryKeys.diagnostics)?.isInvalidated).toBe(true)
    expect(client.getQueryState(queryKeys.diagnosticHistory(20))?.isInvalidated).toBe(true)
    expect(client.getQueryState(queryKeys.diagnosticHistory(50))?.isInvalidated).toBe(true)
    expect(client.getQueryState(queryKeys.diagnostic(31))?.isInvalidated).toBe(false)
  })

  it('invalidates devices and diagnostic summaries on open and again on native reconnection without opening another stream', async () => {
    const client = createTestQueryClient()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    renderEvents({ client })
    const source = MockEventSource.instances[0]

    await openAndFlushConnect(source)
    expect(screen.getByTestId('connection-state')).toHaveTextContent('connected')
    expect(invalidate).toHaveBeenCalledTimes(3)
    invalidate.mockClear()

    act(() => source.fail(MockEventSource.CONNECTING))
    expect(screen.getByTestId('connection-state')).toHaveTextContent('reconnecting')

    act(() => source.open())
    expect(screen.getByTestId('connection-state')).toHaveTextContent('connected')
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(3))
    expect(MockEventSource.instances).toHaveLength(1)
    expect(invalidate.mock.calls.map(([filters]) => filters?.queryKey)).toEqual(
      expect.arrayContaining([queryKeys.devices, queryKeys.diagnostics, queryKeys.diagnosticHistoryRoot]),
    )

    act(() => source.fail(MockEventSource.CLOSED))
    expect(screen.getByTestId('connection-state')).toHaveTextContent('disconnected')
  })

  it('refetches active React Query data after a device event and updates the UI without remounting', async () => {
    let deviceStatus = 'ONLINE'
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.endsWith('/devices')) return jsonResponse([makeDevice({ monitoringStatus: deviceStatus })])
      return jsonResponse({})
    })
    vi.stubGlobal('fetch', fetchMock)

    renderEvents({ children: <DevicesProbe /> })
    expect(await screen.findByText('ONLINE')).toBeInTheDocument()
    const deviceCalls = () => fetchMock.mock.calls.filter(([input]) => String(input).endsWith('/devices')).length
    expect(deviceCalls()).toBe(1)

    const source = MockEventSource.instances[0]
    await openAndFlushConnect(source)
    await waitFor(() => expect(deviceCalls()).toBe(2))

    deviceStatus = 'OFFLINE'
    act(() => {
      source.emit('device.status.changed', makeDeviceStatusEnvelope({ currentStatus: 'OFFLINE' }))
    })
    await waitFor(() => expect(screen.getByTestId('device-status')).toHaveTextContent('OFFLINE'))
    expect(deviceCalls()).toBe(3)
  })

  it('refetches every active authoritative resource after resync.required, including health', async () => {
    let deviceStatus = 'ONLINE'
    let healthStatus = 'DEGRADED'
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.endsWith('/devices')) return jsonResponse([makeDevice({ monitoringStatus: deviceStatus })])
      if (url.endsWith('/health')) return jsonResponse(makeHealth({ overallStatus: healthStatus }))
      return jsonResponse({})
    })
    vi.stubGlobal('fetch', fetchMock)

    renderEvents({ children: <ResourcesProbe /> })
    expect(await screen.findByText('ONLINE')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByTestId('health-status')).toHaveTextContent('DEGRADED'))
    const count = (suffix: string) =>
      fetchMock.mock.calls.filter(([input]) => String(input).endsWith(suffix)).length
    expect(count('/devices')).toBe(1)
    expect(count('/health')).toBe(1)

    const source = MockEventSource.instances[0]
    await openAndFlushConnect(source)
    await waitFor(() => expect(count('/devices')).toBe(2))
    expect(count('/health')).toBe(1)

    deviceStatus = 'OFFLINE'
    healthStatus = 'HEALTHY'
    act(() => source.emit('resync.required', makeResyncEnvelope()))
    await waitFor(() => expect(screen.getByTestId('device-status')).toHaveTextContent('OFFLINE'))
    await waitFor(() => expect(screen.getByTestId('health-status')).toHaveTextContent('HEALTHY'))
    expect(count('/devices')).toBe(3)
    expect(count('/health')).toBe(2)
  })

  it('ignores malformed JSON, unknown event types, unexpected versions, and mismatched envelopes', async () => {
    const client = createTestQueryClient()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    renderEvents({ client })
    const source = MockEventSource.instances[0]
    await openAndFlushConnect(source)
    invalidate.mockClear()

    const valid = makeDeviceStatusEnvelope()
    act(() => {
      source.emit('device.status.changed', '{broken json')
      source.emit('device.status.changed', { ...valid, version: 2 })
      source.emit('device.status.changed', { ...valid, type: 'sentinel.report.published' })
      source.emit('device.status.changed', { ...valid, payload: 'not-an-object' })
      source.emit('some.unknown.event', { ...valid, type: 'some.unknown.event' })
      source.emit('message', valid)
    })
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 30))
    })

    expect(invalidate).not.toHaveBeenCalled()
    expect(screen.getByTestId('connection-state')).toHaveTextContent('connected')

    act(() => source.emit('device.status.changed', valid))
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(1))
    expect(invalidate).toHaveBeenCalledWith(
      expect.objectContaining({ queryKey: queryKeys.devices }),
      { cancelRefetch: false },
    )
  })
})

describe('event query factories used by invalidation', () => {
  it('keeps diagnostic detail keys outside the invalidated history prefix', () => {
    expect(queryKeys.diagnosticHistory(20)).toEqual(['diagnostics', 'history', 20])
    expect(queryKeys.diagnosticHistory(50)).toEqual(['diagnostics', 'history', 50])
    expect(queryKeys.diagnosticHistoryRoot).toEqual(['diagnostics', 'history'])
    expect(queryKeys.diagnostic(31)).toEqual(['diagnostics', 'detail', 31])
    expect(queryKeys.diagnostics).toEqual(['diagnostics', 'latest'])
    expect(diagnosticQuery(31).queryKey).toEqual(['diagnostics', 'detail', 31])
    expect(diagnosticsQuery().queryKey).toEqual(['diagnostics', 'latest'])
    expect(diagnosticHistoryQuery(50).queryKey).toEqual(['diagnostics', 'history', 50])
  })
})
