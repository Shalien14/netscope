import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import { MemoryRouter } from 'react-router'
import { OverviewPage } from './OverviewPage'
import { queryKeys } from '../../lib/api/queries'
import type {
  DeviceResponse,
  DiagnosticHistoryResponse,
  DiagnosticReportResponse,
  HealthHistoryResponse,
  HealthResponse,
} from '../../types/api'

afterEach(cleanup)

const health: HealthResponse = {
  snapshotId: 14,
  snapshotTimestamp: '2026-12-01T10:22:00Z',
  overallStatus: 'DEGRADED',
  gatewayStatus: 'HEALTHY',
  externalConnectivityStatus: 'DEGRADED',
  dnsStatus: 'HEALTHY',
  networkQuality: 'ELEVATED',
  qualityFindings: ['External latency is elevated.'],
  assessmentExplanation: 'External connectivity is impaired.',
  assessmentConditions: ['One configured external target did not respond.'],
  contributingMeasurements: ['Internet reachability'],
  externalLatency: {
    target: '1.1.1.1', minimumMillis: 13, averageMillis: 27.5,
    maximumMillis: 44, sampleCount: 3, measuredAt: '2026-12-01T10:22:00Z',
  },
  externalPacketLoss: {
    target: '1.1.1.1', totalProbes: 5, successfulProbes: 4,
    failedProbes: 1, lossPercentage: 20, measuredAt: '2026-12-01T10:22:00Z',
  },
}

const report: DiagnosticReportResponse = {
  reportId: 31,
  reportTimestamp: '2026-12-01T10:23:00Z',
  summary: 'External connectivity may be impaired.',
  findingCount: 1,
  findings: [{
    id: 'SNTL-UPSTREAM-01', category: 'CONNECTIVITY', severity: 'WARNING', confidence: 'MEDIUM',
    title: 'Possible upstream issue', explanation: 'The gateway responded while external probes did not.',
    supportingEvidence: [], recommendedNextAction: 'Review upstream connectivity.',
    detectedAt: '2026-12-01T10:23:00Z',
  }],
}

function renderOverview() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: Infinity, staleTime: Infinity } } })
  client.setQueryData(queryKeys.system, {
    applicationName: 'NetScope', apiStatus: 'UP', startedAt: '2026-12-01T10:00:00Z', serverTime: '2026-12-01T10:23:00Z',
  })
  client.setQueryData(queryKeys.interfaces, [{ name: 'en0', displayName: 'Wi-Fi', ipAddress: '192.168.1.20', status: 'UP', loopback: false }])
  client.setQueryData(queryKeys.gateway, { available: true, ipAddress: '192.168.1.1', interfaceName: 'en0' })
  client.setQueryData(queryKeys.subnet, { available: true, interfaceName: 'en0', localIpAddress: '192.168.1.20', networkAddress: '192.168.1.0', broadcastAddress: '192.168.1.255', prefixLength: 24 })
  const devices: DeviceResponse[] = [
    { id: 'd1', ipAddresses: ['192.168.1.11'], discoverySources: ['ARP_CACHE'], firstSeen: '2026-12-01T10:00:00Z', lastObserved: '2026-12-01T10:20:00Z', monitoringStatus: 'ONLINE' },
    { id: 'd2', ipAddresses: ['192.168.1.12'], discoverySources: ['ACTIVE_PROBE'], firstSeen: '2026-12-01T10:00:00Z', lastObserved: '2026-12-01T10:20:00Z', monitoringStatus: 'SUSPECTED_OFFLINE' },
  ]
  client.setQueryData(queryKeys.devices, devices)
  client.setQueryData(queryKeys.health, health)
  client.setQueryData<HealthHistoryResponse>(queryKeys.healthHistory(20), { limit: 20, count: 0, snapshots: [] })
  client.setQueryData(queryKeys.diagnostics, report)
  client.setQueryData<DiagnosticHistoryResponse>(queryKeys.diagnosticHistory(20), { limit: 20, count: 1, reports: [report] })

  return render(<QueryClientProvider client={client}><MemoryRouter><OverviewPage /></MemoryRouter></QueryClientProvider>)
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
  })

  it('shows explicit empty history when no historical samples are returned', () => {
    renderOverview()
    expect(screen.getByText('No latency history yet')).toBeInTheDocument()
  })
})
