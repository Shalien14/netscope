import { QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { OverviewPage } from './OverviewPage'
import { queryKeys } from '../../lib/api/queries'
import {
  createTestQueryClient,
  makeDevice,
  makeDiagnosticHistory,
  makeHealth,
  makeHealthHistory,
  makeReport,
  makeSystem,
} from '../../test/fixtures'

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

const health = makeHealth({
  gatewayLatency: undefined,
  gatewayPacketLoss: undefined,
})

const report = makeReport({
  reportId: 31,
  reportTimestamp: '2026-12-01T10:23:00Z',
  summary: 'External connectivity may be impaired.',
  findings: [{
    id: 'SNTL-UPSTREAM-01',
    category: 'CONNECTIVITY',
    severity: 'WARNING',
    confidence: 'MEDIUM',
    title: 'Possible upstream issue',
    explanation: 'The gateway responded while external probes did not.',
    supportingEvidence: [],
    recommendedNextAction: 'Review upstream connectivity.',
    detectedAt: '2026-12-01T10:23:00Z',
  }],
})

const secondReport = makeReport({
  reportId: 32,
  reportTimestamp: '2026-12-01T11:23:00Z',
  summary: 'DNS resolution is slow.',
  findingCount: 0,
  findings: [],
})

type SeedOptions = {
  health?: boolean
  healthHistory?: boolean
  diagnostics?: boolean
  diagnosticHistory?: boolean
  network?: boolean
  devices?: boolean
}

function seedBase(client: ReturnType<typeof createTestQueryClient>, options: SeedOptions = {}) {
  const {
    health: seedHealth = true,
    healthHistory: seedHistory = true,
    diagnostics = true,
    diagnosticHistory = true,
    network = true,
    devices = true,
  } = options
  client.setQueryData(queryKeys.system, makeSystem())
  if (network) {
    client.setQueryData(queryKeys.interfaces, [{
      name: 'en0', displayName: 'Wi-Fi', ipAddress: '192.168.1.20', status: 'UP', loopback: false,
    }])
    client.setQueryData(queryKeys.gateway, { available: true, ipAddress: '192.168.1.1', interfaceName: 'en0' })
    client.setQueryData(queryKeys.subnet, {
      available: true,
      interfaceName: 'en0',
      localIpAddress: '192.168.1.20',
      networkAddress: '192.168.1.0',
      broadcastAddress: '192.168.1.255',
      prefixLength: 24,
    })
  }
  if (devices) {
    client.setQueryData(queryKeys.devices, [
      makeDevice({ id: 'd1', ipAddresses: ['192.168.1.11'], monitoringStatus: 'ONLINE' }),
      makeDevice({ id: 'd2', ipAddresses: ['192.168.1.12'], monitoringStatus: 'SUSPECTED_OFFLINE' }),
    ])
  }
  if (seedHealth) client.setQueryData(queryKeys.health, health)
  if (seedHistory) client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
  if (diagnostics) client.setQueryData(queryKeys.diagnostics, report)
  if (diagnosticHistory) {
    client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory({ count: 2, reports: [secondReport, report] }))
  }
  return client
}

function renderOverview(options: SeedOptions = {}, withDetailRoute = false) {
  const client = seedBase(createTestQueryClient(), options)
  const routes = withDetailRoute
    ? (
      <Routes>
        <Route path="/" element={<OverviewPage />} />
        <Route path="/sentinel/:reportId" element={<div>Detail route for report</div>} />
        <Route path="/health" element={<div>Health page route</div>} />
        <Route path="/devices" element={<div>Devices page route</div>} />
        <Route path="/sentinel" element={<div>Sentinel page route</div>} />
        <Route path="/history" element={<div>History page route</div>} />
      </Routes>
    )
    : <OverviewPage />
  return {
    client,
    ...render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/']}>{routes}</MemoryRouter>
      </QueryClientProvider>,
    ),
  }
}

describe('OverviewPage', () => {
  it('renders values provided by the NetScope API without deriving unavailable device states', () => {
    renderOverview()

    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
    expect(screen.getAllByText('DEGRADED')).toHaveLength(2)
    expect(screen.getByText('192.168.1.1')).toBeInTheDocument()
    expect(screen.getByText('192.168.1.20')).toBeInTheDocument()
    expect(screen.getByText('2')).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()
    expect(screen.getByText('20.0%')).toBeInTheDocument()
    expect(screen.getAllByText('Possible upstream issue')).toHaveLength(2)
    expect(screen.getByText('FINDINGS')).toBeInTheDocument()
    // Snapshot age is shown alongside the actual recorded time.
    expect(screen.getByText(/Recorded/)).toBeInTheDocument()
  })

  it('shows explicit empty history when no historical samples are returned', () => {
    renderOverview()
    expect(screen.getByText('No latency history yet')).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()
  })

  it('links recent activity entries directly to their diagnostic report detail pages', async () => {
    const user = userEvent.setup()
    renderOverview({}, true)

    const first = screen.getByRole('link', { name: /Open diagnostic report #32/i })
    const second = screen.getByRole('link', { name: /Open diagnostic report #31/i })
    expect(first).toHaveAttribute('href', '/sentinel/32')
    expect(second).toHaveAttribute('href', '/sentinel/31')

    // The entry content stays inside a single link per report.
    expect(within(first).getByText('Diagnostic assessment completed')).toBeInTheDocument()
    expect(within(second).getByText('Possible upstream issue')).toBeInTheDocument()

    await user.click(second)
    expect(screen.getByText('Detail route for report')).toBeInTheDocument()
  })

  it('preserves existing Overview links to health, devices, sentinel, and history', async () => {
    const user = userEvent.setup()
    renderOverview({}, true)

    expect(screen.getByRole('link', { name: 'Open network health' })).toHaveAttribute('href', '/health')
    expect(screen.getByRole('link', { name: /Device inventory/i })).toHaveAttribute('href', '/devices')
    expect(screen.getByRole('link', { name: /Health details/i })).toHaveAttribute('href', '/health')
    expect(screen.getByRole('link', { name: /All findings/i })).toHaveAttribute('href', '/sentinel')
    expect(screen.getByRole('link', { name: /View history/i })).toHaveAttribute('href', '/history')

    await user.click(screen.getByRole('link', { name: 'Open network health' }))
    expect(screen.getByText('Health page route')).toBeInTheDocument()
  })

  it('keeps health metrics visible while latency history is still loading', async () => {
    // History requests never resolve; every other query is already seeded.
    vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})))
    renderOverview({ healthHistory: false })

    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()
    expect(screen.getByText('20.0%')).toBeInTheDocument()
    expect(screen.getByText('Loading latency history')).toBeInTheDocument()
    // The current quality/DNS metrics are not held back by the chart.
    expect(screen.getByText('12.0 ms')).toBeInTheDocument()
    expect(screen.getByText('ELEVATED')).toBeInTheDocument()
  })

  it('shows health metrics even when the history request fails, without calling it empty or hiding data', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    renderOverview({ healthHistory: false })

    expect(await screen.findByText('History unavailable')).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()
    // A failed history request is an error with its own retry, not "no latency history".
    expect(screen.queryByText('No latency history yet')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again: History unavailable' })).toBeInTheDocument()
  })

  it('distinguishes a failed health request from a missing health snapshot', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    renderOverview({ health: false, healthHistory: false })

    expect(await screen.findByRole('heading', { name: 'Health data unavailable' })).toBeInTheDocument()
    expect(screen.getByText(/This is an API failure, not a missing measurement/i)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Retry health request' })).toBeInTheDocument()
    expect(screen.getAllByText('Unavailable').length).toBeGreaterThanOrEqual(2)
    expect(screen.getAllByText('Health request failed').length).toBeGreaterThanOrEqual(2)
    expect(screen.queryByText('Not reported')).not.toBeInTheDocument()
  })

  it('shows a no-snapshot state for a 404 health response separately from API failures', async () => {
    const notFound = new Response(JSON.stringify({
      code: 'NOT_FOUND',
      message: 'The requested resource was not found.',
      timestamp: '2026-12-01T10:24:00Z',
    }), { status: 404, headers: { 'Content-Type': 'application/json' } })
    vi.stubGlobal('fetch', vi.fn(async () => notFound.clone()))
    renderOverview({ health: false, healthHistory: false })

    expect(await screen.findByRole('heading', { name: 'No health snapshot yet' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Health data unavailable' })).not.toBeInTheDocument()
    expect(screen.getAllByText(/Health checks run continuously while NetScope is running/i).length).toBeGreaterThanOrEqual(2)
    // The health panel shows the 404 empty state with its own heading context.
    expect(screen.getByText('No health snapshot')).toBeInTheDocument()
    expect(screen.queryByText('Health data unavailable')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Retry health request' })).not.toBeInTheDocument()
  })

  it('labels missing measurements as Not reported rather than failed', () => {
    const client = seedBase(createTestQueryClient())
    client.setQueryData(queryKeys.health, makeHealth({
      externalLatency: undefined,
      gatewayLatency: undefined,
      externalPacketLoss: undefined,
      gatewayPacketLoss: undefined,
    }))
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/']}>
          <OverviewPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(screen.getAllByText('Not reported')).toHaveLength(2)
    expect(screen.getAllByText('Not included in this snapshot')).toHaveLength(2)
    expect(screen.queryByText('Health request failed')).not.toBeInTheDocument()
  })

  it('keeps cached health data visible with a partial warning when a refresh fails', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const { client } = renderOverview()

    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()

    await act(async () => {
      await client.invalidateQueries({ queryKey: queryKeys.health })
    })

    expect(await screen.findByText(/Refreshing health data failed\. Showing the most recently retrieved assessment/i)).toBeInTheDocument()
    expect(screen.getByText(/Refreshing health measurements failed\. Showing the most recently retrieved values/i)).toBeInTheDocument()
    // The cached assessment stays visible instead of being replaced by an error page.
    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
    expect(screen.getByText('27.5 ms')).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByText('Loading latest network health')).not.toBeInTheDocument())
  })

  it('shows per-row pending and error states for network path details independently', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/network/gateway')) {
        return new Response(JSON.stringify({ available: true, ipAddress: '192.168.1.1', interfaceName: 'en0' }), {
          status: 200, headers: { 'Content-Type': 'application/json' },
        })
      }
      return new Response(JSON.stringify({ code: 'INTERNAL_ERROR', message: 'boom' }), {
        status: 500, headers: { 'Content-Type': 'application/json' },
      })
    })
    vi.stubGlobal('fetch', fetchMock)
    renderOverview({ network: false })

    // Gateway resolves quickly; subnet/interfaces fail after the single permitted retry.
    expect(await screen.findByText('Interface request failed', {}, { timeout: 3000 })).toBeInTheDocument()
    // Both the local address and subnet rows report the failed subnet request.
    expect(await screen.findAllByText('Subnet request failed')).toHaveLength(2)
    expect(await screen.findByText('192.168.1.1')).toBeInTheDocument()
    expect(screen.getByText('via en0')).toBeInTheDocument()
  })

  it('shows recent activity and report errors independently from health', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    renderOverview({ diagnostics: false, diagnosticHistory: false })

    expect(await screen.findByText('Report unavailable')).toBeInTheDocument()
    expect(await screen.findByText('History unavailable')).toBeInTheDocument()
    // Health data remains intact.
    expect(screen.getByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again: Report unavailable' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again: History unavailable' })).toBeInTheDocument()
  })

  it('describes the overview latency chart and points to the accessible table on the Health page', async () => {
    const historySnapshot = makeHealth({ snapshotId: 13, snapshotTimestamp: '2026-12-01T09:52:00Z' })
    const client = seedBase(createTestQueryClient())
    client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory({ count: 2, snapshots: [health, historySnapshot] }))
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/']}>
          <OverviewPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    const chart = await screen.findByRole('img', { name: 'Latency history with 2 measured snapshots' }, { timeout: 3000 })
    expect(chart).toHaveAccessibleDescription(/Area chart of measured average latency/i)
    expect(chart).toHaveAccessibleDescription(/Snapshots without a latency measurement are not plotted or connected/i)
    expect(chart).toHaveAccessibleDescription(/Open Network health for the full history with an accessible data table/i)
  })
})
