import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'
import { TrafficPage } from './TrafficPage'
import {
  createTestQueryClient,
  makeDevice,
} from '../../test/fixtures'
import {
  queryKeys,
} from '../../lib/api/queries'

const now = '2026-12-01T10:00:00Z'

afterEach(() => cleanup())

function renderTraffic() {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.trafficRates, {
    generatedAt: now,
    staleAfterSeconds: 30,
    scopes: [
      {
        scope: 'HOST_TRAFFIC',
        valueKind: 'MEASURED',
        uploadBytesPerSecond: 1024,
        downloadBytesPerSecond: 2048,
        stale: false,
        sourceIds: ['macos-netstat'],
      },
      {
        scope: 'NETWORK_TOTAL',
        valueKind: 'UNSUPPORTED',
        stale: false,
        detail: 'No network-total source is configured.',
        sourceIds: [],
      },
      {
        scope: 'DEVICE_ACCOUNTING',
        valueKind: 'UNSUPPORTED',
        stale: false,
        detail: 'Whole-network per-device accounting requires a configured per-device source.',
        sourceIds: [],
      },
    ],
    entities: [],
  })
  const summary = (period: string) => ({
    generatedAt: now,
    period,
    window: { from: now, toInclusive: now },
    hostTraffic: {
      valueKind: 'MEASURED',
      uploadBytes: 1024,
      downloadBytes: 2048,
      measurementCount: 1,
      lastMeasuredAt: now,
      stale: false,
    },
    networkTotal: {
      valueKind: 'UNSUPPORTED',
      measurementCount: 0,
      stale: false,
      detail: 'No network-total source is configured.',
    },
    perDevice: {
      valueKind: 'UNSUPPORTED',
      measurementCount: 0,
      stale: false,
      detail: 'Host interface counters cannot identify devices.',
    },
    unattributed: {
      valueKind: 'UNATTRIBUTED',
      measurementCount: 0,
      stale: false,
      detail: 'No unattributed traffic was recorded.',
    },
  })
  for (const period of ['day', 'week', 'month'] as const) {
    client.setQueryData(queryKeys.trafficSummary(period), summary(period))
  }
  client.setQueryData(queryKeys.trafficDevices('day', 10, 'total'), {
    generatedAt: now,
    period: 'day',
    window: { from: now, toInclusive: now },
    sort: 'total',
    limit: 10,
    count: 0,
    devices: [],
  })
  client.setQueryData(queryKeys.devices, [makeDevice()])
  client.setQueryData(queryKeys.trafficHistory({
    resolution: 'hour',
  }), {
    generatedAt: now,
    resolution: 'hour',
    window: { from: now, toInclusive: now },
    scope: 'HOST_TRAFFIC',
    valueKind: 'MEASURED',
    detail: 'No measured traffic in this range.',
    bucketCount: 0,
    buckets: [],
  })
  client.setQueryData(queryKeys.trafficUnattributed('day'), {
    generatedAt: now,
    period: 'day',
    window: { from: now, toInclusive: now },
    valueKind: 'UNATTRIBUTED',
    measurementCount: 0,
    stale: false,
    detail: 'No unattributed traffic was recorded.',
    byReason: [],
    bySource: [],
  })
  client.setQueryData(queryKeys.trafficSources, {
    generatedAt: now,
    count: 1,
    sources: [{
      sourceId: 'macos-netstat',
      type: 'MACOS_INTERFACE',
      scope: 'HOST_TRAFFIC',
      displayName: 'macOS interface counters',
      description: 'Collector-host interface counters.',
      capabilities: {
        perDevice: false,
        directional: true,
        ipv6: true,
        cumulativeCounters: true,
        requiresElevatedPrivileges: false,
      },
      health: {
        status: 'ACTIVE',
        lastAttemptAt: now,
        lastSuccessAt: now,
      },
      firstSeenAt: now,
      lastSeenAt: now,
    }],
  })
  client.setQueryData(queryKeys.trafficCoverage, {
    assessedAt: now,
    capabilityStatus: 'PARTIAL',
    coverageStatus: 'PARTIAL',
    domains: [{ domainId: 'lan', networkId: 'home', segmentId: 'lan', sourceId: 'macos-netstat',
      observationPoint: 'en0', addressScopes: ['192.168.1.0/24'], direction: 'BOTH',
      measurementScope: 'HOST_TRAFFIC', downstreamBehindNat: false, identityCorrelatable: true }],
    gaps: [{ reason: 'INTERFACE_COUNTERS_ONLY', segmentId: 'lan', sourceId: 'macos-netstat',
      detail: 'Source reports interface or aggregate counters only' }],
    overlaps: [{ firstDomainId: 'a', secondDomainId: 'b', reason: 'overlapping address scopes and direction' }],
  })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <TrafficPage />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('TrafficPage', () => {
  it('shows measured host rates and explicit unsupported per-device state', () => {
    renderTraffic()

    expect(screen.getByRole('heading', { name: 'Current rates' })).toBeInTheDocument()
    expect(screen.getByText('1.0 KB/s')).toBeInTheDocument()
    expect(screen.getByText('2.0 KB/s')).toBeInTheDocument()
    expect(screen.getAllByText('UNSUPPORTED').length).toBeGreaterThan(0)
    expect(screen.getAllByText('Host interface counters cannot identify devices.').length).toBeGreaterThan(0)
    expect(screen.getByRole('heading', { name: 'Traffic sources' })).toBeInTheDocument()
    expect(screen.getByText('macOS interface counters')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Network measurement coverage' })).toBeInTheDocument()
    expect(screen.getByText('INTERFACE COUNTERS ONLY')).toBeInTheDocument()
    expect(screen.getByText(/Potentially overlapping sources/)).toBeInTheDocument()
  })
})
