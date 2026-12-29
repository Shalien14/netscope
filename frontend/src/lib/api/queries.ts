import { queryOptions } from '@tanstack/react-query'
import { ApiRequestError, apiGet } from './client'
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
} from '../../types/api'

const FRESH_FOR = 20_000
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
}

export const systemQuery = () => queryOptions({
  queryKey: queryKeys.system,
  queryFn: ({ signal }) => apiGet<SystemResponse>('system', { signal }),
  staleTime: 10_000,
  refetchInterval: 30_000,
  retry: false,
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
  staleTime: FRESH_FOR,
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
