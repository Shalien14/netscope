import { QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { HealthPage } from './HealthPage'
import { queryKeys } from '../../lib/api/queries'
import {
  createTestQueryClient,
  makeHealth,
  makeHealthHistory,
  makeLatency,
  makePacketLoss,
  makeSystem,
} from '../../test/fixtures'
import type { HealthHistoryResponse, HealthResponse } from '../../types/api'

const NOW = Date.parse('2026-12-01T10:24:00Z')

beforeEach(() => {
  vi.spyOn(Date, 'now').mockReturnValue(NOW)
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

function renderHealth(
  health: HealthResponse | undefined,
  history: HealthHistoryResponse = makeHealthHistory(),
  freshness?: { clock?: () => number; staleAfterMs?: number },
) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  if (health) client.setQueryData(queryKeys.health, health)
  client.setQueryData(queryKeys.healthHistory(20), history)
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <HealthPage freshness={freshness} />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

function makeChartSnapshots() {
  const older = makeHealth({
    snapshotId: 13,
    snapshotTimestamp: '2026-12-01T09:52:00Z',
    gatewayLatency: makeLatency({ averageMillis: 2, measuredAt: '2026-12-01T09:52:00Z' }),
    externalLatency: makeLatency({ averageMillis: 21, measuredAt: '2026-12-01T09:52:00Z' }),
    gatewayPacketLoss: makePacketLoss({ lossPercentage: 0, target: '192.168.1.1', measuredAt: '2026-12-01T09:52:00Z' }),
    externalPacketLoss: makePacketLoss({ lossPercentage: 0, measuredAt: '2026-12-01T09:52:00Z' }),
  })
  const latest = makeHealth()
  return { latest, older }
}

describe('HealthPage', () => {
  it('renders the latest health snapshot, quality assessment, measurements, and DNS details', () => {
    renderHealth(makeHealth())

    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
    expect(screen.getAllByText('DEGRADED')).toHaveLength(4)
    expect(screen.getAllByText('HEALTHY').length).toBeGreaterThanOrEqual(3)
    expect(screen.getAllByText('ELEVATED').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('External latency is elevated.')).toBeInTheDocument()
    expect(screen.getByText('One configured external target did not respond.')).toBeInTheDocument()
    expect(screen.getByText('Internet reachability')).toBeInTheDocument()
    expect(screen.getByText('2m old')).toBeInTheDocument()
    expect(screen.getByText(/checks network health continuously/i)).toBeInTheDocument()
    expect(screen.getByText('Gateway latency')).toBeInTheDocument()
    expect(screen.getByText('External TCP connect latency')).toBeInTheDocument()
    expect(screen.getByText('External packet-loss diagnostic')).toBeInTheDocument()
    expect(screen.getByText(/TCP connect latency is the time to establish the TCP connection, not ICMP round-trip time/i)).toBeInTheDocument()
    expect(screen.getByText(/Packet loss is a separate reachability diagnostic and is unavailable when no reachability responses are observed/i)).toBeInTheDocument()
    expect(screen.getByText('DNS resolution latency')).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()
    expect(screen.getByText('20.0%')).toBeInTheDocument()
    expect(screen.getAllByText('Minimum').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('Maximum').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('api.example.test').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('5 of 6')).toBeInTheDocument()
    expect(screen.getAllByText('192.168.1.1').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('1.1.1.1').length).toBeGreaterThanOrEqual(1)
    expect(document.querySelector(`time[datetime="${makeHealth().snapshotTimestamp}"]`)).not.toBeNull()
  })

  it('handles missing optional measurements without fabricating values', () => {
    renderHealth(makeHealth({
      externalLatency: undefined,
      externalPacketLoss: undefined,
      gatewayPacketLoss: undefined,
      dns: undefined,
      dnsLatency: undefined,
      qualityFindings: [],
      assessmentConditions: [],
      contributingMeasurements: [],
    }))

    expect(screen.getAllByText('No measurement reported')).toHaveLength(4)
    expect(screen.getByText('No DNS measurement detail was included in this health snapshot.')).toBeInTheDocument()
    expect(screen.getByText('No quality findings were reported for this snapshot.')).toBeInTheDocument()
    expect(screen.getByText('No assessment conditions were reported.')).toBeInTheDocument()
    expect(screen.getByText('No contributing measurements were listed.')).toBeInTheDocument()
    expect(screen.queryByText('27.5 ms')).not.toBeInTheDocument()
    expect(screen.getByText('3.0 ms')).toBeInTheDocument()
  })

  it('renders historical latency and packet-loss charts from persisted snapshots', async () => {
    const { latest, older } = makeChartSnapshots()
    renderHealth(latest, makeHealthHistory({ count: 2, snapshots: [latest, older] }))

    expect(screen.getByText(/2 OF LIMIT 20/)).toBeInTheDocument()
    const latencyChart = await screen.findByRole('img', { name: 'Latency history across 2 snapshots' }, { timeout: 3000 })
    const packetLossChart = await screen.findByRole('img', { name: 'Packet-loss history across 2 snapshots' }, { timeout: 3000 })
    expect(latencyChart).toBeInTheDocument()
    expect(packetLossChart).toBeInTheDocument()
    expect(latencyChart).toHaveAccessibleDescription(/Line chart of average latency in milliseconds/i)
    expect(packetLossChart).toHaveAccessibleDescription(/Line chart of packet loss as a percentage/i)
    expect(latencyChart).toHaveAccessibleDescription(/data table below lists the same timestamps and values/i)
    // Non-color distinction: lines differ by dash pattern and the legend names the style.
    expect(latencyChart).toHaveAccessibleDescription(/solid blue line and gateway is the dashed green line/i)
    expect(packetLossChart).toHaveAccessibleDescription(/solid red line and gateway loss is the dashed amber line/i)
    expect(screen.getByText('Latency history')).toBeInTheDocument()
    expect(screen.getByText('Packet-loss history')).toBeInTheDocument()
  })

  it('provides accessible data tables with timestamps and actual values for the charts', () => {
    const { latest, older } = makeChartSnapshots()
    renderHealth(latest, makeHealthHistory({ count: 2, snapshots: [latest, older] }))

    const latencyTable = screen.getByRole('table', { name: /Average latency in milliseconds for each persisted health snapshot/i })
    expect(latencyTable).toHaveAccessibleName(/External latency is TCP connect time on port 443, not ICMP round-trip time/i)
    expect(within(latencyTable).getByRole('columnheader', { name: 'External TCP connect latency' })).toBeInTheDocument()
    const latencyRows = within(latencyTable).getAllByRole('row')
    // Header row + oldest-to-newest data rows.
    expect(latencyRows).toHaveLength(3)
    // Rows are chronological (oldest first) and each carries a real <time> with the snapshot timestamp.
    expect(within(latencyRows[1]).getByRole('rowheader').querySelector('time')).toHaveAttribute('datetime', '2026-12-01T09:52:00Z')
    expect(within(latencyRows[1]).getByRole('rowheader').textContent?.trim().length).toBeGreaterThan(0)
    expect(within(latencyRows[1]).getByText('2.0 ms')).toBeInTheDocument()
    expect(within(latencyRows[1]).getByText('21.0 ms')).toBeInTheDocument()
    expect(within(latencyRows[2]).getByRole('rowheader').querySelector('time')).toHaveAttribute('datetime', '2026-12-01T10:22:00Z')
    expect(within(latencyRows[2]).getByText('3.0 ms')).toBeInTheDocument()
    expect(within(latencyRows[2]).getByText('27.5 ms')).toBeInTheDocument()
    expect(latencyTable.querySelectorAll('time[datetime]')).toHaveLength(2)
    expect(latencyTable.querySelector('time[datetime="2026-12-01T09:52:00Z"]')).not.toBeNull()
    expect(latencyTable.querySelector('time[datetime="2026-12-01T10:22:00Z"]')).not.toBeNull()

    const lossTable = screen.getByRole('table', { name: /Failed probe percentage for each persisted health snapshot/i })
    expect(lossTable).toHaveAccessibleName(/External packet loss is a separate reachability diagnostic/i)
    expect(within(lossTable).getByRole('columnheader', { name: 'External packet-loss diagnostic' })).toBeInTheDocument()
    const lossRows = within(lossTable).getAllByRole('row')
    expect(lossRows).toHaveLength(3)
    expect(within(lossRows[1]).getAllByText('0.0%')).toHaveLength(2)
    expect(within(lossRows[2]).getByText('0.0%')).toBeInTheDocument()
    expect(within(lossRows[2]).getByText('20.0%')).toBeInTheDocument()
    expect(lossTable.querySelectorAll('time[datetime]')).toHaveLength(2)

    // The table section is labelled and the scroll regions are focusable for keyboard users.
    expect(screen.getByRole('heading', { name: 'Chart data tables' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Latency history data' })).toHaveAttribute('tabindex', '0')
    expect(screen.getByRole('region', { name: 'Packet-loss history data' })).toHaveAttribute('tabindex', '0')
  })

  it('marks missing chart values as Not measured instead of interpolating or fabricating them', async () => {
    const older = makeHealth({
      snapshotId: 13,
      snapshotTimestamp: '2026-12-01T09:52:00Z',
      gatewayLatency: undefined,
      externalLatency: makeLatency({ averageMillis: 21, measuredAt: '2026-12-01T09:52:00Z' }),
      gatewayPacketLoss: makePacketLoss({ lossPercentage: 2, target: '192.168.1.1', measuredAt: '2026-12-01T09:52:00Z' }),
      externalPacketLoss: undefined,
    })
    const latest = makeHealth()
    renderHealth(latest, makeHealthHistory({ count: 2, snapshots: [latest, older] }))

    const latencyTable = screen.getByRole('table', { name: /Average latency in milliseconds/i })
    const olderRow = within(latencyTable).getAllByRole('row')[1]
    expect(within(olderRow).getByText('Not measured')).toBeInTheDocument()
    expect(within(olderRow).getByText('21.0 ms')).toBeInTheDocument()
    expect(latencyTable.querySelectorAll('td')).toHaveLength(4)
    expect(within(latencyTable).getAllByText('Not measured')).toHaveLength(1)

    const lossTable = screen.getByRole('table', { name: /Failed probe percentage/i })
    const olderLossRow = within(lossTable).getAllByRole('row')[1]
    expect(within(olderLossRow).getByText('2.0%')).toBeInTheDocument()
    expect(within(olderLossRow).getByText('Not measured')).toBeInTheDocument()
    expect(screen.getByText(/values are never interpolated or filled in/i)).toBeInTheDocument()

    // Charts still render with the measured points; missing values are gaps, not zero.
    expect(await screen.findByRole('img', { name: 'Latency history across 2 snapshots' }, { timeout: 3000 })).toBeInTheDocument()
    expect(await screen.findByRole('img', { name: 'Packet-loss history across 2 snapshots' }, { timeout: 3000 })).toBeInTheDocument()
  })

  it('omits a data table when every snapshot lacks that measurement', () => {
    const latest = makeHealth({
      gatewayLatency: undefined,
      externalLatency: undefined,
      gatewayPacketLoss: undefined,
      externalPacketLoss: undefined,
    })
    renderHealth(latest, makeHealthHistory({
      count: 1,
      snapshots: [latest],
    }))

    expect(screen.getByText('No chartable measurements yet')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Chart data tables' })).not.toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })

  it('shows meaningful chart empty states when history has no measurements', () => {
    renderHealth(makeHealth(), makeHealthHistory({
      count: 1,
      snapshots: [makeHealth({
        gatewayLatency: undefined,
        externalLatency: undefined,
        gatewayPacketLoss: undefined,
        externalPacketLoss: undefined,
      })],
    }))

    expect(screen.getByText('No chartable measurements yet')).toBeInTheDocument()
  })

  it('shows an empty history state when no snapshots are returned while keeping latest health visible', () => {
    renderHealth(makeHealth(), makeHealthHistory())

    expect(screen.getByText('No health history yet')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
  })

  it('keeps latest health visible when history retrieval fails', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.system, makeSystem())
    client.setQueryData(queryKeys.health, makeHealth())
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <HealthPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('Health history unavailable')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
  })

  it('clearly indicates a stale health snapshot and continuous assessment guidance', () => {
    vi.spyOn(Date, 'now').mockReturnValue(Date.parse('2026-12-01T10:40:00Z'))
    renderHealth(makeHealth())

    expect(screen.getByText('18m old')).toBeInTheDocument()
    expect(screen.getByText('Stale')).toBeInTheDocument()
    expect(screen.getByText(/more than 5 minutes old/i)).toBeInTheDocument()
    expect(screen.getByText(/NetScope checks health continuously/i)).toBeInTheDocument()
    expect(screen.getByText(/Device presence is monitored separately about every 30 seconds/i)).toBeInTheDocument()
  })

  it('updates snapshot age and staleness on a client timer, and cleans up polling on unmount', () => {
    vi.useFakeTimers()
    const fetchMock = vi.fn(async () => new Response(JSON.stringify(makeHealth()), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    }))
    vi.stubGlobal('fetch', fetchMock)
    let clockNow = NOW
    const clock = () => clockNow
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.system, makeSystem())
    client.setQueryData(queryKeys.health, makeHealth())
    client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())

    const { unmount } = render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <HealthPage freshness={{ clock }} />
        </MemoryRouter>
      </QueryClientProvider>,
    )
    expect(screen.getByText('2m old')).toBeInTheDocument()
    expect(screen.queryByText(/more than 5 minutes old/i)).not.toBeInTheDocument()

    // Cross from 4m59s to 5m00s: still not stale because the threshold is strict (> 5 minutes).
    clockNow = Date.parse('2026-12-01T10:27:00Z')
    act(() => {
      vi.advanceTimersByTime(3 * 60_000)
    })
    expect(screen.getByText('5m old')).toBeInTheDocument()
    expect(screen.queryByText('Stale')).not.toBeInTheDocument()
    expect(vi.getTimerCount()).toBeGreaterThan(0)

    // One more tick crosses the 5 minute boundary and shows the warning.
    clockNow = Date.parse('2026-12-01T10:27:01Z')
    act(() => {
      vi.advanceTimersByTime(1_000)
    })
    expect(screen.getByText('Stale')).toBeInTheDocument()
    expect(screen.getByText(/more than 5 minutes old/i)).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalled()

    unmount()
    const callsAtUnmount = fetchMock.mock.calls.length
    expect(vi.getTimerCount()).toBe(0)
    // No request is issued after unmount.
    clockNow = Date.parse('2026-12-01T10:50:00Z')
    act(() => {
      vi.advanceTimersByTime(30 * 60_000)
    })
    expect(fetchMock).toHaveBeenCalledTimes(callsAtUnmount)
  })

  it('supports a configurable staleness threshold and reports it in the warning', () => {
    renderHealth(makeHealth(), makeHealthHistory(), {
      clock: () => NOW, // snapshot is exactly 2 minutes old
      staleAfterMs: 2 * 60_000,
    })
    expect(screen.queryByText('Stale')).not.toBeInTheDocument()
    cleanup()

    renderHealth(makeHealth(), makeHealthHistory(), {
      clock: () => Date.parse('2026-12-01T10:24:01Z'),
      staleAfterMs: 2 * 60_000,
    })
    expect(screen.getByText('Stale')).toBeInTheDocument()
    expect(screen.getByText(/more than 2 minutes old \(stale threshold: 2 minutes\)/i)).toBeInTheDocument()
  })

  it('shows a 404 empty state when no health snapshot is available', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'NOT_FOUND',
      message: 'The requested resource was not found.',
      timestamp: '2026-12-01T10:24:00Z',
    }), { status: 404, headers: { 'Content-Type': 'application/json' } })))
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <HealthPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('No health snapshot available')).toBeInTheDocument()
  })

  it('shows an API error state when health data cannot be retrieved', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <HealthPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('Health data unavailable')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Try again/ })).toBeInTheDocument()
  })
})
