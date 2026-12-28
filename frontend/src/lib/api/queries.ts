import { queryOptions } from '@tanstack/react-query'
import { apiGet } from './client'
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

export const queryKeys = {
  system: ['system'] as const,
  interfaces: ['network', 'interfaces'] as const,
  gateway: ['network', 'gateway'] as const,
  subnet: ['network', 'subnet'] as const,
  devices: ['devices'] as const,
  health: ['health', 'latest'] as const,
  healthHistory: ['health', 'history', 20] as const,
  diagnostics: ['diagnostics', 'latest'] as const,
  diagnosticHistory: ['diagnostics', 'history', 20] as const,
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
})

export const gatewayQuery = () => queryOptions({
  queryKey: queryKeys.gateway,
  queryFn: ({ signal }) => apiGet<GatewayResponse>('network/gateway', { signal }),
  staleTime: FRESH_FOR,
})

export const subnetQuery = () => queryOptions({
  queryKey: queryKeys.subnet,
  queryFn: ({ signal }) => apiGet<SubnetResponse>('network/subnet', { signal }),
  staleTime: FRESH_FOR,
})

export const devicesQuery = () => queryOptions({
  queryKey: queryKeys.devices,
  queryFn: ({ signal }) => apiGet<DeviceResponse[]>('devices', { signal }),
  staleTime: FRESH_FOR,
})

export const healthQuery = () => queryOptions({
  queryKey: queryKeys.health,
  queryFn: ({ signal }) => apiGet<HealthResponse>('health', { signal }),
  staleTime: FRESH_FOR,
})

export const healthHistoryQuery = () => queryOptions({
  queryKey: queryKeys.healthHistory,
  queryFn: ({ signal }) => apiGet<HealthHistoryResponse>('health/history?limit=20', { signal }),
  staleTime: FRESH_FOR,
})

export const diagnosticsQuery = () => queryOptions({
  queryKey: queryKeys.diagnostics,
  queryFn: ({ signal }) => apiGet<DiagnosticReportResponse>('diagnostics', { signal }),
  staleTime: FRESH_FOR,
})

export const diagnosticHistoryQuery = () => queryOptions({
  queryKey: queryKeys.diagnosticHistory,
  queryFn: ({ signal }) => apiGet<DiagnosticHistoryResponse>('diagnostics/history?limit=20', { signal }),
  staleTime: FRESH_FOR,
})
