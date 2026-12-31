import { queryOptions } from '@tanstack/react-query'
import { ApiRequestError, apiGet, apiPost } from './client'
import type {
  DeviceResponse,
  DiagnosticHistoryResponse,
  DiagnosticReportResponse,
  GatewayResponse,
  HealthHistoryResponse,
  HealthResponse,
  NetworkInterfaceResponse,
  SubnetResponse,
  SystemResponse,
  TrafficDeviceUsageDetail,
  TrafficCoverageResponse,
  TrafficDeviceUsageListResponse,
  TrafficHistoryResolution,
  TrafficHistoryResponse,
  TrafficPeriod,
  TrafficRatesResponse,
  TrafficSourcesResponse,
  TrafficUnattributedResponse,
  TrafficUsageSummary,
  TrafficReconciliationResponse,
  TrafficPeriodComparisonResponse,
  TrafficConfidenceDistributionResponse,
  TrafficAttributionDecisionResponse,
  TrafficSourceSelectionDecisionResponse,
  TrafficAuditPageResponse,
  SystemManagementResponse,
} from '../../types/api'

const FRESH_FOR = 20_000
const HEALTH_FRESH_FOR = 2_000
export const DEFAULT_HISTORY_LIMIT = 20
export const MIN_HISTORY_LIMIT = 1
export const MAX_HISTORY_LIMIT = 100

export function normalizeHistoryLimit(limit: number = DEFAULT_HISTORY_LIMIT): number {
  if (!Number.isFinite(limit)) return DEFAULT_HISTORY_LIMIT
  return Math.min(MAX_HISTORY_LIMIT, Math.max(MIN_HISTORY_LIMIT, Math.trunc(limit)))
}

export function isNotFoundError(error: unknown): boolean {
  return error instanceof ApiRequestError && error.status === 404
}

// Normal 4xx responses (including 404) are not transient; never retry them.
// Other failures get a single retry.
export function shouldRetryQuery(failureCount: number, error: unknown): boolean {
  if (error instanceof ApiRequestError && error.status >= 400 && error.status < 500) return false
  return failureCount < 1
}

export function retryQuery(failureCount: number, error: Error): boolean {
  return shouldRetryQuery(failureCount, error)
}

export const queryKeys = {
  system: ['system'] as const,
  systemManagement: ['system', 'management', 'status'] as const,
  interfaces: ['network', 'interfaces'] as const,
  gateway: ['network', 'gateway'] as const,
  subnet: ['network', 'subnet'] as const,
  devices: ['devices'] as const,
  health: ['health', 'latest'] as const,
  healthHistory: (limit: number = DEFAULT_HISTORY_LIMIT) =>
    ['health', 'history', normalizeHistoryLimit(limit)] as const,
  diagnostics: ['diagnostics', 'latest'] as const,
  diagnosticHistoryRoot: ['diagnostics', 'history'] as const,
  diagnosticHistory: (limit: number = DEFAULT_HISTORY_LIMIT) =>
    ['diagnostics', 'history', normalizeHistoryLimit(limit)] as const,
  diagnostic: (id: number) => ['diagnostics', 'detail', id] as const,
  trafficSummary: (period: TrafficPeriod = 'day') => ['traffic', 'summary', period] as const,
  trafficRates: ['traffic', 'rates'] as const,
  trafficDevices: (period: TrafficPeriod, limit: number, sort: 'total' | 'upload' | 'download') =>
    ['traffic', 'devices', period, limit, sort] as const,
  trafficDeviceUsage: (deviceId: string, period: TrafficPeriod) =>
    ['traffic', 'device-usage', deviceId, period] as const,
  trafficHistory: (params: {
    resolution: TrafficHistoryResolution
    from?: string
    to?: string
    deviceId?: string
  }) => ['traffic', 'history', params.resolution, params.from ?? '', params.to ?? '', params.deviceId ?? ''] as const,
  trafficUnattributed: (period: TrafficPeriod = 'day') => ['traffic', 'unattributed', period] as const,
  trafficSources: ['traffic', 'sources'] as const,
  trafficCoverage: ['traffic', 'coverage'] as const,
  trafficReconciliation: ['traffic', 'reconciliation'] as const,
  trafficComparison: (period: TrafficPeriod) => ['traffic', 'comparison', period] as const,
  trafficConfidenceDistribution: (period: TrafficPeriod) => ['traffic', 'confidence-distribution', period] as const,
  trafficAttributionDecisions: (limit: number) => ['traffic', 'attribution-decisions', limit] as const,
  trafficSourceSelectionDecisions: (domainId: string, limit: number) => ['traffic', 'source-selection-decisions', domainId, limit] as const,
  trafficAttributionPage: (page: number, pageSize: number, snapshotAt?: string) => ['traffic', 'attribution-page', page, pageSize, snapshotAt ?? ''] as const,
  trafficSourceSelectionPage: (domainId: string, page: number, pageSize: number, snapshotAt?: string) => ['traffic', 'source-selection-page', domainId, page, pageSize, snapshotAt ?? ''] as const,
  trafficSourceSelectionDecision: (decisionId?: number) => ['traffic', 'source-selection-decision', decisionId ?? 0] as const,
}

export const TRAFFIC_MIN_LIMIT = 1
export const TRAFFIC_MAX_LIMIT = 100

export function normalizeTrafficLimit(limit: number = 10): number {
  if (!Number.isFinite(limit)) return 10
  return Math.min(TRAFFIC_MAX_LIMIT, Math.max(TRAFFIC_MIN_LIMIT, Math.trunc(limit)))
}

export const systemQuery = () => queryOptions({
  queryKey: queryKeys.system,
  queryFn: ({ signal }) => apiGet<SystemResponse>('system', { signal }),
  staleTime: 10_000,
  refetchInterval: 30_000,
  retry: false,
})

export const systemManagementStatusQuery = () => queryOptions({
  queryKey: queryKeys.systemManagement,
  queryFn: ({ signal }) => apiGet<SystemManagementResponse>('system/management/status', { signal }),
  staleTime: 2_000,
  refetchInterval: 3_000,
  retry: retryQuery,
})

export const restartSystemMutation = () => ({
  mutationFn: () => apiPost<SystemManagementResponse>('system/management/restart'),
})

export const resetSystemMutation = () => ({
  mutationFn: (confirmation: string) => apiPost<SystemManagementResponse, { confirmation: string }>(
    'system/management/reset', { confirmation }),
})

export const interfacesQuery = () => queryOptions({
  queryKey: queryKeys.interfaces,
  queryFn: ({ signal }) => apiGet<NetworkInterfaceResponse[]>('network/interfaces', { signal }),
  staleTime: FRESH_FOR,
  retry: retryQuery,
})

export const gatewayQuery = () => queryOptions({
  queryKey: queryKeys.gateway,
  queryFn: ({ signal }) => apiGet<GatewayResponse>('network/gateway', { signal }),
  staleTime: FRESH_FOR,
  retry: retryQuery,
})

export const subnetQuery = () => queryOptions({
  queryKey: queryKeys.subnet,
  queryFn: ({ signal }) => apiGet<SubnetResponse>('network/subnet', { signal }),
  staleTime: FRESH_FOR,
  retry: retryQuery,
})

export const devicesQuery = () => queryOptions({
  queryKey: queryKeys.devices,
  queryFn: ({ signal }) => apiGet<DeviceResponse[]>('devices', { signal }),
  staleTime: FRESH_FOR,
  retry: retryQuery,
})

export const healthQuery = () => queryOptions({
  queryKey: queryKeys.health,
  queryFn: ({ signal }) => apiGet<HealthResponse>('health', { signal }),
  staleTime: HEALTH_FRESH_FOR,
  refetchInterval: 5_000,
  retry: retryQuery,
})

export const healthHistoryQuery = (limit: number = DEFAULT_HISTORY_LIMIT) => {
  const normalizedLimit = normalizeHistoryLimit(limit)
  return queryOptions({
    queryKey: queryKeys.healthHistory(normalizedLimit),
    queryFn: ({ signal }) =>
      apiGet<HealthHistoryResponse>(`health/history?limit=${normalizedLimit}`, { signal }),
    staleTime: FRESH_FOR,
    retry: retryQuery,
  })
}

export const diagnosticsQuery = () => queryOptions({
  queryKey: queryKeys.diagnostics,
  queryFn: ({ signal }) => apiGet<DiagnosticReportResponse>('diagnostics', { signal }),
  staleTime: FRESH_FOR,
  retry: retryQuery,
})

export const diagnosticHistoryQuery = (limit: number = DEFAULT_HISTORY_LIMIT) => {
  const normalizedLimit = normalizeHistoryLimit(limit)
  return queryOptions({
    queryKey: queryKeys.diagnosticHistory(normalizedLimit),
    queryFn: ({ signal }) =>
      apiGet<DiagnosticHistoryResponse>(`diagnostics/history?limit=${normalizedLimit}`, { signal }),
    staleTime: FRESH_FOR,
    retry: retryQuery,
  })
}

export const diagnosticQuery = (id: number) => queryOptions({
  queryKey: queryKeys.diagnostic(id),
  queryFn: ({ signal }) => apiGet<DiagnosticReportResponse>(`diagnostics/${id}`, { signal }),
  staleTime: FRESH_FOR,
  retry: retryQuery,
  enabled: Number.isInteger(id) && id > 0,
})

export const trafficSummaryQuery = (period: TrafficPeriod = 'day') => queryOptions({
  queryKey: queryKeys.trafficSummary(period),
  queryFn: ({ signal }) => apiGet<TrafficUsageSummary>(`traffic/summary?period=${period}`, { signal }),
  staleTime: 15_000,
  refetchInterval: 30_000,
  retry: retryQuery,
})

export const trafficRatesQuery = () => queryOptions({
  queryKey: queryKeys.trafficRates,
  queryFn: ({ signal }) => apiGet<TrafficRatesResponse>('traffic/rates', { signal }),
  staleTime: 1_000,
  refetchInterval: 2_000,
  retry: retryQuery,
})

export const trafficDevicesQuery = (
  period: TrafficPeriod = 'day',
  limit: number = 10,
  sort: 'total' | 'upload' | 'download' = 'total',
) => {
  const normalizedLimit = normalizeTrafficLimit(limit)
  return queryOptions({
    queryKey: queryKeys.trafficDevices(period, normalizedLimit, sort),
    queryFn: ({ signal }) => apiGet<TrafficDeviceUsageListResponse>(
      `traffic/devices?period=${period}&limit=${normalizedLimit}&sort=${sort}`, { signal }),
    staleTime: 15_000,
    refetchInterval: 30_000,
    retry: retryQuery,
  })
}

export const trafficDeviceUsageQuery = (deviceId: string, period: TrafficPeriod = 'day') => queryOptions({
  queryKey: queryKeys.trafficDeviceUsage(deviceId, period),
  queryFn: ({ signal }) => apiGet<TrafficDeviceUsageDetail>(
    `traffic/devices/${encodeURIComponent(deviceId)}/usage?period=${period}`, { signal }),
  staleTime: 15_000,
  retry: retryQuery,
  enabled: /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(deviceId),
})

export const trafficHistoryQuery = (params: {
  resolution: TrafficHistoryResolution
  from?: string
  to?: string
  deviceId?: string
}) => {
  const search = new URLSearchParams({ resolution: params.resolution })
  if (params.from) search.set('from', params.from)
  if (params.to) search.set('to', params.to)
  if (params.deviceId) search.set('deviceId', params.deviceId)
  return queryOptions({
    queryKey: queryKeys.trafficHistory(params),
    queryFn: ({ signal }) => apiGet<TrafficHistoryResponse>(`traffic/history?${search.toString()}`, { signal }),
    staleTime: 30_000,
    refetchInterval: 60_000,
    retry: retryQuery,
  })
}

export const trafficUnattributedQuery = (period: TrafficPeriod = 'day') => queryOptions({
  queryKey: queryKeys.trafficUnattributed(period),
  queryFn: ({ signal }) => apiGet<TrafficUnattributedResponse>(`traffic/unattributed?period=${period}`, { signal }),
  staleTime: 15_000,
  refetchInterval: 30_000,
  retry: retryQuery,
})

export const trafficSourcesQuery = () => queryOptions({
  queryKey: queryKeys.trafficSources,
  queryFn: ({ signal }) => apiGet<TrafficSourcesResponse>('traffic/sources', { signal }),
  staleTime: 15_000,
  refetchInterval: 30_000,
  retry: retryQuery,
})

export const trafficCoverageQuery = () => queryOptions({
  queryKey: queryKeys.trafficCoverage,
  queryFn: ({ signal }) => apiGet<TrafficCoverageResponse>('traffic/coverage', { signal }),
  staleTime: 10_000,
  refetchInterval: 30_000,
  retry: retryQuery,
})

export const trafficReconciliationQuery = () => queryOptions({
  queryKey: queryKeys.trafficReconciliation,
  queryFn: ({ signal }) => apiGet<TrafficReconciliationResponse>('traffic/reconciliation', { signal }),
  staleTime: 15_000,
  refetchInterval: 30_000,
  retry: retryQuery,
})

export const trafficComparisonQuery = (period: TrafficPeriod) => queryOptions({
  queryKey: queryKeys.trafficComparison(period),
  queryFn: ({ signal }) => apiGet<TrafficPeriodComparisonResponse>(`traffic/comparison?period=${period}`, { signal }),
  staleTime: 30_000,
  refetchInterval: false,
  retry: retryQuery,
})

export const trafficConfidenceDistributionQuery = (period: TrafficPeriod) => queryOptions({
  queryKey: queryKeys.trafficConfidenceDistribution(period),
  queryFn: ({ signal }) => apiGet<TrafficConfidenceDistributionResponse>(`traffic/confidence-distribution?period=${period}`, { signal }),
  staleTime: 30_000,
  refetchInterval: false,
  retry: retryQuery,
})

export const trafficAttributionDecisionsQuery = (limit = 50) => queryOptions({
  queryKey: queryKeys.trafficAttributionDecisions(limit),
  queryFn: ({ signal }) => apiGet<TrafficAttributionDecisionResponse[]>(`traffic/attribution/decisions?limit=${limit}`, { signal }),
  staleTime: 30_000,
  retry: retryQuery,
})

export const trafficSourceSelectionDecisionsQuery = (domainId: string, limit = 50) => queryOptions({
  queryKey: queryKeys.trafficSourceSelectionDecisions(domainId, limit),
  queryFn: ({ signal }) => apiGet<TrafficSourceSelectionDecisionResponse[]>(`traffic/source-selection/decisions?domainId=${encodeURIComponent(domainId)}&limit=${limit}`, { signal }),
  staleTime: 30_000,
  retry: retryQuery,
  enabled: Boolean(domainId),
})

export const trafficAttributionPageQuery = (page: number, pageSize = 10, snapshotAt?: string) => queryOptions({
  queryKey: queryKeys.trafficAttributionPage(page, pageSize, snapshotAt),
  queryFn: ({ signal }) => {
    const search = new URLSearchParams({ page: String(page), pageSize: String(pageSize) })
    if (snapshotAt) search.set('snapshotAt', snapshotAt)
    return apiGet<TrafficAuditPageResponse<TrafficAttributionDecisionResponse>>(`traffic/attribution/decisions?${search}`, { signal })
  },
  staleTime: 30_000,
  retry: retryQuery,
})

export const trafficSourceSelectionPageQuery = (domainId: string, page: number, pageSize = 10, snapshotAt?: string) => queryOptions({
  queryKey: queryKeys.trafficSourceSelectionPage(domainId, page, pageSize, snapshotAt),
  queryFn: ({ signal }) => {
    const search = new URLSearchParams({ domainId, page: String(page), pageSize: String(pageSize) })
    if (snapshotAt) search.set('snapshotAt', snapshotAt)
    return apiGet<TrafficAuditPageResponse<TrafficSourceSelectionDecisionResponse>>(`traffic/source-selection/decisions?${search}`, { signal })
  },
  staleTime: 30_000,
  retry: retryQuery,
  enabled: Boolean(domainId),
})

export const trafficSourceSelectionDecisionQuery = (decisionId?: number) => queryOptions({
  queryKey: queryKeys.trafficSourceSelectionDecision(decisionId),
  queryFn: ({ signal }) => apiGet<TrafficSourceSelectionDecisionResponse>(`traffic/source-selection/decisions/${decisionId}`, { signal }),
  staleTime: 30_000,
  retry: retryQuery,
  enabled: Number.isInteger(decisionId) && (decisionId ?? 0) > 0,
})
