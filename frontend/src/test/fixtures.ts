import { QueryClient } from '@tanstack/react-query'
import type {
  DeviceResponse,
  DiagnosticEvidenceResponse,
  DiagnosticFindingResponse,
  DiagnosticHistoryResponse,
  DiagnosticReportResponse,
  DnsHealthResponse,
  HealthHistoryResponse,
  HealthResponse,
  LatencyResponse,
  PacketLossResponse,
  SystemResponse,
} from '../types/api'

export const SNAPSHOT_TIME = '2026-12-01T10:22:00Z'

export function makeSystem(overrides: Partial<SystemResponse> = {}): SystemResponse {
  return {
    applicationName: 'NetScope',
    apiStatus: 'UP',
    startedAt: '2026-12-01T10:00:00Z',
    serverTime: '2026-12-01T10:23:00Z',
    ...overrides,
  }
}

export function makeLatency(overrides: Partial<LatencyResponse> = {}): LatencyResponse {
  return {
    target: '1.1.1.1',
    minimumMillis: 13,
    averageMillis: 27.5,
    maximumMillis: 44,
    sampleCount: 3,
    measuredAt: SNAPSHOT_TIME,
    ...overrides,
  }
}

export function makePacketLoss(overrides: Partial<PacketLossResponse> = {}): PacketLossResponse {
  return {
    target: '1.1.1.1',
    totalProbes: 5,
    successfulProbes: 4,
    failedProbes: 1,
    lossPercentage: 20,
    measuredAt: SNAPSHOT_TIME,
    ...overrides,
  }
}

export function makeDns(overrides: Partial<DnsHealthResponse> = {}): DnsHealthResponse {
  return {
    status: 'HEALTHY',
    totalQueries: 6,
    successfulQueries: 5,
    failedQueries: 1,
    failedHostnames: ['api.example.test'],
    resolutionLatency: makeLatency({ target: 'dns', minimumMillis: 8, averageMillis: 12, maximumMillis: 19 }),
    measuredAt: SNAPSHOT_TIME,
    ...overrides,
  }
}

export function makeHealth(overrides: Partial<HealthResponse> = {}): HealthResponse {
  return {
    snapshotId: 14,
    snapshotTimestamp: SNAPSHOT_TIME,
    overallStatus: 'DEGRADED',
    gatewayStatus: 'HEALTHY',
    externalConnectivityStatus: 'DEGRADED',
    dnsStatus: 'HEALTHY',
    dns: makeDns(),
    gatewayLatency: makeLatency({ target: '192.168.1.1', minimumMillis: 1, averageMillis: 3, maximumMillis: 5, sampleCount: 4 }),
    externalLatency: makeLatency(),
    dnsLatency: makeLatency({ target: 'dns', minimumMillis: 8, averageMillis: 12, maximumMillis: 19 }),
    gatewayPacketLoss: makePacketLoss({ target: '192.168.1.1', totalProbes: 4, successfulProbes: 4, failedProbes: 0, lossPercentage: 0 }),
    externalPacketLoss: makePacketLoss(),
    networkQuality: 'ELEVATED',
    qualityFindings: ['External latency is elevated.'],
    assessmentExplanation: 'External connectivity is impaired.',
    assessmentConditions: ['One configured external target did not respond.'],
    contributingMeasurements: ['Internet reachability'],
    assessedAt: SNAPSHOT_TIME,
    ...overrides,
  }
}

export function makeHealthHistory(overrides: Partial<HealthHistoryResponse> = {}): HealthHistoryResponse {
  return { limit: 20, count: 0, snapshots: [], ...overrides }
}

export function makeDevice(overrides: Partial<DeviceResponse> = {}): DeviceResponse {
  return {
    id: '11111111-1111-4111-8111-111111111111',
    ipAddresses: ['192.168.1.11'],
    macAddress: 'AA:BB:CC:DD:EE:01',
    hostname: 'laptop',
    interfaceName: 'en0',
    discoverySources: ['ARP_CACHE'],
    firstSeen: '2026-12-01T09:00:00Z',
    lastObserved: '2026-12-01T10:20:00Z',
    monitoringStatus: 'ONLINE',
    lastMonitoringEvaluationTime: '2026-12-01T10:20:00Z',
    ...overrides,
  }
}

export function makeEvidence(overrides: Partial<DiagnosticEvidenceResponse> = {}): DiagnosticEvidenceResponse {
  return {
    source: 'DNS probe',
    observation: '2 hostnames failed',
    observedAt: SNAPSHOT_TIME,
    ...overrides,
  }
}

export function makeFinding(overrides: Partial<DiagnosticFindingResponse> = {}): DiagnosticFindingResponse {
  return {
    id: 'SNTL-DNS-01',
    category: 'DNS',
    severity: 'WARNING',
    confidence: 'HIGH',
    title: 'DNS resolution issue',
    explanation: 'Configured DNS checks failed.',
    supportingEvidence: [makeEvidence()],
    recommendedNextAction: 'Check the configured resolver.',
    detectedAt: SNAPSHOT_TIME,
    ...overrides,
  }
}

export function makeReport(overrides: Partial<DiagnosticReportResponse> = {}): DiagnosticReportResponse {
  const findings = overrides.findings ?? [makeFinding()]
  return {
    reportId: 31,
    reportTimestamp: SNAPSHOT_TIME,
    summary: 'DNS resolution is failing.',
    findingCount: findings.length,
    findings,
    ...overrides,
  }
}

export function makeDiagnosticHistory(overrides: Partial<DiagnosticHistoryResponse> = {}): DiagnosticHistoryResponse {
  return { limit: 20, count: 0, reports: [], ...overrides }
}

export function createTestQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
        retryDelay: 0,
        gcTime: Infinity,
        staleTime: Infinity,
        retryOnMount: false,
      },
    },
  })
}
