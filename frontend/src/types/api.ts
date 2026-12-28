export interface SystemResponse {
  applicationName: string
  version?: string
  apiStatus: string
  startedAt: string
  serverTime: string
}

export interface NetworkInterfaceResponse {
  name: string
  displayName: string
  macAddress?: string
  ipAddress: string
  status: 'UP' | 'DOWN' | string
  loopback: boolean
}

export interface GatewayResponse {
  available: boolean
  ipAddress?: string
  interfaceName?: string
}

export interface SubnetResponse {
  available: boolean
  interfaceName?: string
  localIpAddress?: string
  networkAddress?: string
  broadcastAddress?: string
  prefixLength?: number
}

export type DeviceStatus = 'UNKNOWN' | 'ONLINE' | 'SUSPECTED_OFFLINE' | 'OFFLINE' | string

export interface DeviceResponse {
  id: string
  ipAddresses: string[]
  macAddress?: string
  hostname?: string
  interfaceName?: string
  discoverySources: string[]
  firstSeen: string
  lastObserved: string
  monitoringStatus: DeviceStatus
  lastMonitoringEvaluationTime?: string
}

export type HealthStatus = 'UNKNOWN' | 'HEALTHY' | 'DEGRADED' | 'UNAVAILABLE' | string
export type NetworkQuality = 'UNKNOWN' | 'GOOD' | 'ELEVATED' | 'POOR' | string

export interface LatencyResponse {
  target: string
  minimumMillis: number
  averageMillis: number
  maximumMillis: number
  sampleCount: number
  measuredAt: string
}

export interface PacketLossResponse {
  target: string
  totalProbes: number
  successfulProbes: number
  failedProbes: number
  lossPercentage: number
  measuredAt: string
}

export interface DnsHealthResponse {
  status: HealthStatus
  totalQueries: number
  successfulQueries: number
  failedQueries: number
  failedHostnames: string[]
  resolutionLatency?: LatencyResponse
  measuredAt: string
}

export interface HealthResponse {
  snapshotId?: number
  snapshotTimestamp: string
  overallStatus: HealthStatus
  gatewayStatus: HealthStatus
  externalConnectivityStatus: HealthStatus
  dnsStatus: HealthStatus
  dns?: DnsHealthResponse
  gatewayLatency?: LatencyResponse
  externalLatency?: LatencyResponse
  dnsLatency?: LatencyResponse
  gatewayPacketLoss?: PacketLossResponse
  externalPacketLoss?: PacketLossResponse
  networkQuality: NetworkQuality
  qualityFindings: string[]
  assessmentExplanation: string
  assessmentConditions: string[]
  contributingMeasurements: string[]
  assessedAt?: string
}

export interface HealthHistoryResponse {
  limit: number
  count: number
  snapshots: HealthResponse[]
}

export type DiagnosticSeverity = 'INFO' | 'WARNING' | 'CRITICAL' | string

export interface DiagnosticEvidenceResponse {
  source: string
  observation: string
  observedAt?: string
}

export interface DiagnosticFindingResponse {
  id: string
  category: string
  severity: DiagnosticSeverity
  confidence: string
  title: string
  explanation: string
  supportingEvidence: DiagnosticEvidenceResponse[]
  recommendedNextAction: string
  detectedAt: string
}

export interface DiagnosticReportResponse {
  reportId: number
  reportTimestamp: string
  summary: string
  findingCount: number
  findings: DiagnosticFindingResponse[]
}

export interface DiagnosticHistoryResponse {
  limit: number
  count: number
  reports: DiagnosticReportResponse[]
}

export interface ApiErrorResponse {
  code: string
  message: string
  timestamp: string
}
