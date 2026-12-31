import type { Page } from '@playwright/test'
import { installEventSourceMock } from './events'
import type {
  DeviceResponse,
  DiagnosticHistoryResponse,
  DiagnosticReportResponse,
  HealthHistoryResponse,
  HealthResponse,
  LatencyResponse,
  NetworkInterfaceResponse,
  PacketLossResponse,
  SubnetResponse,
  SystemResponse,
  GatewayResponse,
  TrafficDeviceUsageListResponse,
  TrafficHistoryResponse,
  TrafficRatesResponse,
  TrafficSourcesResponse,
  TrafficUnattributedResponse,
  TrafficUsageSummary,
  TrafficCoverageResponse,
  TrafficReconciliationResponse,
  TrafficPeriodComparisonResponse,
  TrafficConfidenceDistributionResponse,
  TrafficAttributionDecisionResponse,
  TrafficSourceSelectionDecisionResponse,
  SystemManagementResponse,
} from '../../src/types/api'

export type ApiRouteName =
  | 'system'
  | 'interfaces'
  | 'gateway'
  | 'subnet'
  | 'devices'
  | 'health'
  | 'healthHistory'
  | 'diagnostics'
  | 'diagnosticHistory'
  | 'diagnosticDetail'
  | 'trafficSummary'
  | 'trafficRates'
  | 'trafficDevices'
  | 'trafficHistory'
  | 'trafficUnattributed'
  | 'trafficSources'
  | 'trafficCoverage'
  | 'trafficReconciliation'
  | 'trafficComparison'
  | 'trafficConfidenceDistribution'
  | 'trafficAttributionDecisions'
  | 'trafficSourceSelectionDecisions'
  | 'systemManagementStatus'

export interface ApiData {
  system: SystemResponse
  interfaces: NetworkInterfaceResponse[]
  gateway: GatewayResponse
  subnet: SubnetResponse
  devices: DeviceResponse[]
  health: HealthResponse
  healthHistory: HealthHistoryResponse
  diagnostics: DiagnosticReportResponse
  diagnosticHistory: DiagnosticHistoryResponse
  diagnosticDetail: DiagnosticReportResponse
  trafficSummary: TrafficUsageSummary
  trafficRates: TrafficRatesResponse
  trafficDevices: TrafficDeviceUsageListResponse
  trafficHistory: TrafficHistoryResponse
  trafficUnattributed: TrafficUnattributedResponse
  trafficSources: TrafficSourcesResponse
  trafficCoverage: TrafficCoverageResponse
  trafficReconciliation: TrafficReconciliationResponse
  trafficComparison: TrafficPeriodComparisonResponse
  trafficConfidenceDistribution: TrafficConfidenceDistributionResponse
  trafficAttributionDecisions: TrafficAttributionDecisionResponse[]
  trafficSourceSelectionDecisions: TrafficSourceSelectionDecisionResponse[]
  systemManagementStatus: SystemManagementResponse
}

export interface MockContext {
  name: ApiRouteName
  url: URL
  /** 1-based call count for this endpoint name. */
  call: number
  data: ApiData
}

export type MockResponse =
  | { kind: 'json'; body: unknown; status?: number }
  | { kind: 'error'; status: number; code?: string; message?: string }
  | { kind: 'abort' }
  | { kind: 'hang' }

export type MockHandler = MockResponse | ((context: MockContext) => MockResponse | Promise<MockResponse>)

export interface InstallApiMockOptions {
  data?: ApiData
  overrides?: Partial<Record<ApiRouteName, MockHandler>>
  /** Optional artificial delay in ms before a mocked response is sent. */
  delayMs?: number | ((name: ApiRouteName, url: URL) => number | undefined)
}

export interface ApiRequestRecord {
  name: ApiRouteName | 'unknown'
  path: string
  search: string
  url: string
}

export interface ApiMock {
  data: ApiData
  requests: ApiRequestRecord[]
  count: (name: ApiRouteName) => number
}

export const errorBody = (code: string, message: string) => ({
  code,
  message,
  timestamp: new Date().toISOString(),
})

export function buildApiData(now: number = Date.now()): ApiData {
  const iso = (minutesAgo: number) => new Date(now - minutesAgo * 60_000).toISOString()
  const latestTs = iso(2)
  const olderTs = iso(32)
  const oldestTs = iso(62)
  const reportLatestTs = iso(1)
  const reportOlderTs = iso(21)
  const reportOldestTs = iso(41)

  const latency = (target: string, min: number, avg: number, max: number, ts: string): LatencyResponse => ({
    target,
    minimumMillis: min,
    averageMillis: avg,
    maximumMillis: max,
    sampleCount: 4,
    measuredAt: ts,
  })
  const loss = (target: string, failed: number, total: number, pct: number, ts: string): PacketLossResponse => ({
    target,
    totalProbes: total,
    successfulProbes: total - failed,
    failedProbes: failed,
    lossPercentage: pct,
    measuredAt: ts,
  })

  const baseHealthFields = {
    overallStatus: 'DEGRADED',
    gatewayStatus: 'HEALTHY',
    externalConnectivityStatus: 'DEGRADED',
    dnsStatus: 'HEALTHY',
    networkQuality: 'ELEVATED',
    qualityFindings: ['External latency is elevated.'],
    assessmentExplanation: 'External connectivity is impaired.',
    assessmentConditions: ['One configured external target did not respond.'],
    contributingMeasurements: ['Internet reachability'],
  }

  const latestHealth: HealthResponse = {
    snapshotId: 14,
    snapshotTimestamp: latestTs,
    assessedAt: latestTs,
    ...baseHealthFields,
    dns: {
      status: 'HEALTHY',
      totalQueries: 6,
      successfulQueries: 5,
      failedQueries: 1,
      failedHostnames: ['api.example.test'],
      resolutionLatency: latency('dns', 8, 12, 19, latestTs),
      measuredAt: latestTs,
    },
    gatewayLatency: latency('192.168.1.1', 1, 3, 5, latestTs),
    externalLatency: latency('1.1.1.1', 13, 27.5, 44, latestTs),
    dnsLatency: latency('dns', 8, 12, 19, latestTs),
    gatewayPacketLoss: loss('192.168.1.1', 0, 4, 0, latestTs),
    externalPacketLoss: loss('1.1.1.1', 1, 5, 20, latestTs),
  }

  const olderHealth: HealthResponse = {
    snapshotId: 13,
    snapshotTimestamp: olderTs,
    assessedAt: olderTs,
    ...baseHealthFields,
    overallStatus: 'HEALTHY',
    networkQuality: 'GOOD',
    externalConnectivityStatus: 'HEALTHY',
    qualityFindings: [],
    assessmentExplanation: 'Network health is within expected ranges.',
    assessmentConditions: [],
    contributingMeasurements: ['Gateway reachability'],
    dns: {
      status: 'HEALTHY',
      totalQueries: 6,
      successfulQueries: 6,
      failedQueries: 0,
      failedHostnames: [],
      resolutionLatency: latency('dns', 6, 10, 15, olderTs),
      measuredAt: olderTs,
    },
    // Intentionally missing gateway latency to exercise "Not measured" in the data tables.
    gatewayLatency: undefined,
    externalLatency: latency('1.1.1.1', 11, 21, 34, olderTs),
    dnsLatency: latency('dns', 6, 10, 15, olderTs),
    gatewayPacketLoss: loss('192.168.1.1', 0, 4, 0, olderTs),
    // Intentionally missing external loss.
    externalPacketLoss: undefined,
  }

  const oldestHealth: HealthResponse = {
    snapshotId: 12,
    snapshotTimestamp: oldestTs,
    assessedAt: oldestTs,
    ...baseHealthFields,
    overallStatus: 'HEALTHY',
    networkQuality: 'GOOD',
    externalConnectivityStatus: 'HEALTHY',
    qualityFindings: [],
    assessmentExplanation: 'Network health is within expected ranges.',
    assessmentConditions: [],
    contributingMeasurements: ['Gateway reachability'],
    dns: {
      status: 'HEALTHY',
      totalQueries: 6,
      successfulQueries: 6,
      failedQueries: 0,
      failedHostnames: [],
      resolutionLatency: latency('dns', 5, 9, 14, oldestTs),
      measuredAt: oldestTs,
    },
    gatewayLatency: latency('192.168.1.1', 1, 2, 4, oldestTs),
    externalLatency: latency('1.1.1.1', 10, 19, 31, oldestTs),
    dnsLatency: latency('dns', 5, 9, 14, oldestTs),
    gatewayPacketLoss: loss('192.168.1.1', 1, 8, 12.5, oldestTs),
    externalPacketLoss: loss('1.1.1.1', 0, 5, 0, oldestTs),
  }

  const latestReport: DiagnosticReportResponse = {
    reportId: 31,
    reportTimestamp: reportLatestTs,
    summary: 'External connectivity may be impaired.',
    findingCount: 2,
    findings: [
      {
        id: 'SNTL-UPSTREAM-01',
        category: 'CONNECTIVITY',
        severity: 'CRITICAL',
        confidence: 'HIGH',
        title: 'Possible upstream issue',
        explanation: 'The gateway responded while external probes did not.',
        supportingEvidence: [
          { source: 'Gateway probe', observation: 'Gateway reachable', observedAt: reportLatestTs },
          { source: 'External probe', observation: '1 of 5 probes failed', observedAt: reportLatestTs },
        ],
        recommendedNextAction: 'Review upstream connectivity.',
        detectedAt: reportLatestTs,
      },
      {
        id: 'SNTL-DNS-02',
        category: 'DNS',
        severity: 'WARNING',
        confidence: 'MEDIUM',
        title: 'DNS resolution issue',
        explanation: 'One configured DNS hostname failed to resolve.',
        supportingEvidence: [
          { source: 'DNS probe', observation: 'api.example.test failed', observedAt: reportLatestTs },
        ],
        recommendedNextAction: 'Check the configured resolver.',
        detectedAt: reportLatestTs,
      },
    ],
  }

  const olderReport: DiagnosticReportResponse = {
    reportId: 30,
    reportTimestamp: reportOlderTs,
    summary: 'Minor informational finding.',
    findingCount: 1,
    findings: [
      {
        id: 'SNTL-INFO-01',
        category: 'LATENCY',
        severity: 'INFO',
        confidence: 'LOW',
        title: 'Context note',
        explanation: 'Latency was slightly above the recent baseline.',
        supportingEvidence: [],
        recommendedNextAction: 'No action required.',
        detectedAt: reportOlderTs,
      },
    ],
  }

  const oldestReport: DiagnosticReportResponse = {
    reportId: 29,
    reportTimestamp: reportOldestTs,
    summary: 'Network health looked stable.',
    findingCount: 0,
    findings: [],
  }

  const devices: DeviceResponse[] = [
    {
      id: '11111111-1111-4111-8111-111111111111',
      ipAddresses: ['192.168.1.11'],
      macAddress: 'AA:BB:CC:DD:EE:01',
      hostname: 'work-laptop',
      interfaceName: 'en0',
      discoverySources: ['ARP_CACHE', 'ACTIVE_PROBE'],
      firstSeen: iso(600),
      lastObserved: iso(1),
      monitoringStatus: 'ONLINE',
      lastMonitoringEvaluationTime: iso(1),
    },
    {
      id: '22222222-2222-4222-8222-222222222222',
      ipAddresses: ['192.168.1.12'],
      macAddress: 'AA:BB:CC:DD:EE:02',
      hostname: 'living-room-phone',
      interfaceName: 'en0',
      discoverySources: ['ARP_CACHE'],
      firstSeen: iso(480),
      lastObserved: iso(3),
      monitoringStatus: 'SUSPECTED_OFFLINE',
      lastMonitoringEvaluationTime: iso(1),
    },
    {
      id: '33333333-3333-4333-8333-333333333333',
      ipAddresses: ['192.168.1.13'],
      macAddress: undefined,
      hostname: undefined,
      interfaceName: 'en0',
      discoverySources: ['ACTIVE_PROBE'],
      firstSeen: iso(120),
      lastObserved: iso(5),
      monitoringStatus: 'OFFLINE',
      lastMonitoringEvaluationTime: iso(1),
    },
  ]

  return {
    system: {
      applicationName: 'NetScope',
      version: '0.1.0-test',
      apiStatus: 'UP',
      startedAt: iso(120),
      serverTime: iso(0),
    },
    interfaces: [
      { name: 'lo0', displayName: 'Loopback', ipAddress: '127.0.0.1', status: 'UP', loopback: true },
      { name: 'en0', displayName: 'Wi-Fi', ipAddress: '192.168.1.20', status: 'UP', loopback: false },
    ],
    gateway: { available: true, ipAddress: '192.168.1.1', interfaceName: 'en0' },
    subnet: {
      available: true,
      interfaceName: 'en0',
      localIpAddress: '192.168.1.20',
      networkAddress: '192.168.1.0',
      broadcastAddress: '192.168.1.255',
      prefixLength: 24,
    },
    devices,
    health: latestHealth,
    healthHistory: { limit: 20, count: 3, snapshots: [latestHealth, olderHealth, oldestHealth] },
    diagnostics: latestReport,
    diagnosticHistory: { limit: 20, count: 3, reports: [latestReport, olderReport, oldestReport] },
    diagnosticDetail: latestReport,
    trafficSummary: {
      generatedAt: latestTs,
      period: 'day',
      window: { from: oldestTs, toInclusive: latestTs },
      hostTraffic: { valueKind: 'MEASURED', uploadBytes: 4096, downloadBytes: 8192, measurementCount: 2, lastMeasuredAt: latestTs, stale: false },
      networkTotal: { valueKind: 'UNSUPPORTED', measurementCount: 0, stale: false, detail: 'No network-total source is configured.' },
      perDevice: { valueKind: 'UNSUPPORTED', measurementCount: 0, stale: false, detail: 'Host interface counters cannot identify devices.' },
      unattributed: { valueKind: 'UNATTRIBUTED', measurementCount: 0, stale: false, detail: 'No unattributed traffic was recorded.' },
    },
    trafficRates: {
      generatedAt: latestTs,
      staleAfterSeconds: 30,
      scopes: [
        { scope: 'HOST_TRAFFIC', valueKind: 'MEASURED', uploadBytesPerSecond: 512, downloadBytesPerSecond: 1024, stale: false, sourceIds: ['macos-netstat'] },
        { scope: 'NETWORK_TOTAL', valueKind: 'UNSUPPORTED', stale: false, detail: 'No network-total source is configured.', sourceIds: [] },
        { scope: 'DEVICE_ACCOUNTING', valueKind: 'UNSUPPORTED', stale: false, detail: 'Host interface counters cannot identify devices.', sourceIds: [] },
      ],
      entities: [],
    },
    trafficDevices: { generatedAt: latestTs, period: 'day', window: { from: oldestTs, toInclusive: latestTs }, sort: 'total', limit: 10, count: 0, devices: [] },
    trafficHistory: { generatedAt: latestTs, resolution: 'hour', window: { from: oldestTs, toInclusive: latestTs }, scope: 'HOST_TRAFFIC', valueKind: 'MEASURED', detail: 'No measured traffic in this range.', bucketCount: 0, buckets: [] },
    trafficUnattributed: { generatedAt: latestTs, period: 'day', window: { from: oldestTs, toInclusive: latestTs }, valueKind: 'UNATTRIBUTED', measurementCount: 0, stale: false, detail: 'No unattributed traffic was recorded.', byReason: [], bySource: [] },
    trafficSources: { generatedAt: latestTs, count: 1, sources: [{ sourceId: 'macos-netstat', type: 'MACOS_INTERFACE', scope: 'HOST_TRAFFIC', displayName: 'macOS interface counters', capabilities: { perDevice: false, directional: true, ipv6: true, cumulativeCounters: true, requiresElevatedPrivileges: false }, health: { status: 'ACTIVE', lastAttemptAt: latestTs, lastSuccessAt: latestTs }, firstSeenAt: latestTs, lastSeenAt: latestTs }] },
    trafficCoverage: { assessedAt: latestTs, capabilityStatus: 'PARTIAL', coverageStatus: 'PARTIAL', domains: [], gaps: [], overlaps: [] },
    trafficReconciliation: { generatedAt: latestTs, fromInclusive: oldestTs, toInclusive: latestTs, comparable: false, aggregate: { valueKind: 'UNSUPPORTED', measurementCount: 0, stale: false }, attributed: { valueKind: 'UNSUPPORTED', measurementCount: 0, stale: false }, unattributed: { valueKind: 'UNSUPPORTED', measurementCount: 0, stale: false }, sourceIds: [], detail: 'No comparable measurement domain is configured.' },
    trafficComparison: { generatedAt: latestTs, period: 'day', timezone: 'UTC', currentWindow: { from: oldestTs, toInclusive: latestTs }, previousWindow: { from: oldestTs, toInclusive: latestTs }, scopes: [{ scope: 'HOST_TRAFFIC', currentAvailable: false, previousAvailable: false, currentMeasurementCount: 0, previousMeasurementCount: 0, detail: 'No measured comparison data.' }] },
    trafficConfidenceDistribution: { generatedAt: latestTs, period: 'day', window: { from: oldestTs, toInclusive: latestTs }, available: false, detail: 'No attribution data is available.', buckets: [] },
    trafficAttributionDecisions: [],
    trafficSourceSelectionDecisions: [],
    systemManagementStatus: { state: 'RUNNING', backendStatus: 'RUNNING', collectorStatus: 'STOPPED', startedAt: latestTs, lastSuccessfulStartupAt: latestTs, detail: 'NetScope runtime is operational.' },
  }
}

const ROUTE_BY_PATH: Record<string, ApiRouteName> = {
  system: 'system',
  'network/interfaces': 'interfaces',
  'network/gateway': 'gateway',
  'network/subnet': 'subnet',
  devices: 'devices',
  health: 'health',
  'health/history': 'healthHistory',
  diagnostics: 'diagnostics',
  'diagnostics/history': 'diagnosticHistory',
  'traffic/summary': 'trafficSummary',
  'traffic/rates': 'trafficRates',
  'traffic/devices': 'trafficDevices',
  'traffic/history': 'trafficHistory',
  'traffic/unattributed': 'trafficUnattributed',
  'traffic/sources': 'trafficSources',
  'traffic/coverage': 'trafficCoverage',
  'traffic/reconciliation': 'trafficReconciliation',
  'traffic/comparison': 'trafficComparison',
  'traffic/confidence-distribution': 'trafficConfidenceDistribution',
  'traffic/attribution/decisions': 'trafficAttributionDecisions',
  'traffic/source-selection/decisions': 'trafficSourceSelectionDecisions',
  'system/management/status': 'systemManagementStatus',
}

function capHistory<T>(items: T[], url: URL, defaultLimit: number) {
  const raw = url.searchParams.get('limit')
  const parsed = raw && /^-?\d+$/.test(raw) ? Number(raw) : defaultLimit
  const limit = Math.min(100, Math.max(1, Number.isFinite(parsed) ? Math.trunc(parsed) : defaultLimit))
  return { limit, items: items.slice(0, limit) }
}

function defaultBody(name: ApiRouteName, url: URL, data: ApiData): MockResponse {
  if (name === 'healthHistory') {
    const { limit, items } = capHistory(data.healthHistory.snapshots, url, 20)
    return { kind: 'json', body: { limit, count: data.healthHistory.count, snapshots: items } }
  }
  if (name === 'diagnosticHistory') {
    const { limit, items } = capHistory(data.diagnosticHistory.reports, url, 20)
    return { kind: 'json', body: { limit, count: data.diagnosticHistory.count, reports: items } }
  }
  if (name === 'trafficAttributionDecisions' && (url.searchParams.has('page') || url.searchParams.has('pageSize') || url.searchParams.has('snapshotAt'))) {
    const page = Number(url.searchParams.get('page') ?? 1)
    const pageSize = Number(url.searchParams.get('pageSize') ?? 10)
    const start = (page - 1) * pageSize
    return { kind: 'json', body: { items: data.trafficAttributionDecisions.slice(start, start + pageSize), page, pageSize, hasMore: start + pageSize < data.trafficAttributionDecisions.length, snapshotAt: url.searchParams.get('snapshotAt') ?? new Date().toISOString() } }
  }
  if (name === 'trafficSourceSelectionDecisions' && (url.searchParams.has('page') || url.searchParams.has('pageSize') || url.searchParams.has('snapshotAt'))) {
    const page = Number(url.searchParams.get('page') ?? 1)
    const pageSize = Number(url.searchParams.get('pageSize') ?? 10)
    const start = (page - 1) * pageSize
    return { kind: 'json', body: { items: data.trafficSourceSelectionDecisions.slice(start, start + pageSize), page, pageSize, hasMore: start + pageSize < data.trafficSourceSelectionDecisions.length, snapshotAt: url.searchParams.get('snapshotAt') ?? new Date().toISOString() } }
  }
  return { kind: 'json', body: data[name] }
}

/**
 * Installs a catch-all mock for `/api/v1/**`. Every request is recorded so
 * tests can assert request counts (e.g. no duplicate requests on tab changes).
 */
export async function installApiMock(page: Page, options: InstallApiMockOptions = {}): Promise<ApiMock> {
  // The live stream is controlled in-browser so existing REST mocks stay deterministic.
  await installEventSourceMock(page)
  const data = options.data ?? buildApiData()
  const requests: ApiRequestRecord[] = []
  const calls = new Map<ApiRouteName, number>()

  await page.route('**/api/v1/**', async (route) => {
    const url = new URL(route.request().url())
    const rest = url.pathname.replace(/^.*\/api\/v1\//, '')
    let name: ApiRouteName | undefined = ROUTE_BY_PATH[rest]
    let detailId: number | undefined
    const detailMatch = /^diagnostics\/(\d+)$/.exec(rest)
    if (detailMatch) {
      name = 'diagnosticDetail'
      detailId = Number(detailMatch[1])
    }
    const sourceSelectionDetailMatch = /^traffic\/source-selection\/decisions\/(\d+)$/.exec(rest)
    if (sourceSelectionDetailMatch) {
      name = 'trafficSourceSelectionDecisions'
      detailId = Number(sourceSelectionDetailMatch[1])
    }

    if (!name) {
      requests.push({ name: 'unknown', path: url.pathname, search: url.search, url: url.toString() })
      await route.fulfill({
        status: 404,
        contentType: 'application/json',
        body: JSON.stringify(errorBody('NOT_FOUND', 'The requested resource was not found.')),
      })
      return
    }

    requests.push({ name, path: `/api/v1/${rest}`, search: url.search, url: url.toString() })
    const call = (calls.get(name) ?? 0) + 1
    calls.set(name, call)

    const override = options.overrides?.[name]
    let result: MockResponse
    if (override) {
      result = typeof override === 'function'
        ? await override({ name, url, call, data })
        : override
    } else if (name === 'diagnosticDetail' && detailId !== undefined) {
      const report = [data.diagnosticDetail, ...data.diagnosticHistory.reports].find((item) => item.reportId === detailId)
      result = report
        ? { kind: 'json', body: report }
        : { kind: 'error', status: 404, code: 'NOT_FOUND', message: `Diagnostic report ${detailId} was not found.` }
    } else if (name === 'trafficSourceSelectionDecisions' && detailId !== undefined) {
      const decision = data.trafficSourceSelectionDecisions[detailId - 1]
      result = decision
        ? { kind: 'json', body: { ...decision, decisionId: decision.decisionId ?? detailId } }
        : { kind: 'error', status: 404, code: 'NOT_FOUND', message: `Source-selection decision ${detailId} was not found.` }
    } else {
      result = defaultBody(name, url, data)
    }

    if (result.kind === 'hang') {
      await new Promise<void>(() => {})
      return
    }
    if (result.kind === 'abort') {
      await route.abort('failed')
      return
    }
    const delay = typeof options.delayMs === 'function' ? options.delayMs(name, url) : options.delayMs
    if (delay && delay > 0) await new Promise((resolve) => setTimeout(resolve, delay))
    if (result.kind === 'error') {
      await route.fulfill({
        status: result.status,
        contentType: 'application/json',
        body: JSON.stringify(errorBody(result.code ?? 'ERROR', result.message ?? 'Mocked API error.')),
      })
      return
    }
    await route.fulfill({
      status: result.status ?? 200,
      contentType: 'application/json',
      body: JSON.stringify(result.body),
    })
  })

  return {
    data,
    requests,
    count: (name) => requests.filter((item) => item.name === name).length,
  }
}

/** Shorthand for failing every API endpoint with a network error. */
export function failAllApi(status: 'abort' | number = 'abort'): Partial<Record<ApiRouteName, MockHandler>> {
  const names: ApiRouteName[] = [
    'system', 'interfaces', 'gateway', 'subnet', 'devices', 'health',
    'healthHistory', 'diagnostics', 'diagnosticHistory', 'diagnosticDetail',
  ]
  const failure: MockResponse = status === 'abort'
    ? { kind: 'abort' }
    : { kind: 'error', status, message: 'Mocked API failure.' }
  return Object.fromEntries(names.map((name) => [name, failure]))
}

/** Shorthand for a 404 response on the given endpoints (used for "nothing persisted yet" states). */
export function notFoundOn(...names: ApiRouteName[]): Partial<Record<ApiRouteName, MockHandler>> {
  const failure: MockResponse = {
    kind: 'error',
    status: 404,
    code: 'NOT_FOUND',
    message: 'The requested resource was not found.',
  }
  return Object.fromEntries(names.map((name) => [name, failure]))
}
