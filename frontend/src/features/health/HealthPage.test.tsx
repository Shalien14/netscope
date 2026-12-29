import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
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
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

function renderHealth(
  health: HealthResponse | undefined,
  history: HealthHistoryResponse = makeHealthHistory(),
) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  if (health) client.setQueryData(queryKeys.health, health)
  client.setQueryData(queryKeys.healthHistory(20), history)
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <HealthPage />
      </MemoryRouter>
    </QueryClientProvider>,
  )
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
    expect(screen.getByText(/runs health assessments during application startup only/i)).toBeInTheDocument()
    expect(screen.getByText('Gateway latency')).toBeInTheDocument()
    expect(screen.getByText('External latency')).toBeInTheDocument()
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
    const older = makeHealth({
      snapshotId: 13,
      snapshotTimestamp: '2026-12-01T09:52:00Z',
      gatewayLatency: makeLatency({ averageMillis: 2, measuredAt: '2026-12-01T09:52:00Z' }),
      externalLatency: makeLatency({ averageMillis: 21, measuredAt: '2026-12-01T09:52:00Z' }),
      gatewayPacketLoss: makePacketLoss({ lossPercentage: 0, target: '192.168.1.1', measuredAt: '2026-12-01T09:52:00Z' }),
      externalPacketLoss: makePacketLoss({ lossPercentage: 0, measuredAt: '2026-12-01T09:52:00Z' }),
    })
    const latest = makeHealth()
    renderHealth(latest, makeHealthHistory({ count: 2, snapshots: [latest, older] }))

    expect(screen.getByText(/2 OF LIMIT 20/)).toBeInTheDocument()
    expect(
      await screen.findByRole('img', { name: 'Latency history across 2 snapshots' }, { timeout: 3000 }),
    ).toBeInTheDocument()
    expect(
      await screen.findByRole('img', { name: 'Packet-loss history across 2 snapshots' }, { timeout: 3000 }),
    ).toBeInTheDocument()
    expect(screen.getByText('Latency history')).toBeInTheDocument()
    expect(screen.getByText('Packet-loss history')).toBeInTheDocument()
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

  it('clearly indicates a stale health snapshot and the startup-only assessment limitation', () => {
    vi.spyOn(Date, 'now').mockReturnValue(Date.parse('2026-12-01T10:40:00Z'))
    renderHealth(makeHealth())

    expect(screen.getByText('18m old')).toBeInTheDocument()
    expect(screen.getByText(/more than 5 minutes old/i)).toBeInTheDocument()
    expect(screen.getByText(/newer health data may not exist until the service restarts/i)).toBeInTheDocument()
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
