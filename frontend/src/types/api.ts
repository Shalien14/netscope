export interface SystemResponse {
  applicationName: string
  version?: string
  apiStatus: string
  startedAt: string
  serverTime: string
}

export interface SystemManagementResponse {
  state: 'RUNNING' | 'RESTARTING' | 'RESETTING' | 'STOPPED' | 'ERROR' | string
  backendStatus: string
  collectorStatus: string
  startedAt?: string
  lastSuccessfulStartupAt?: string
  detail: string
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

export type TrafficValueKind = 'MEASURED' | 'ESTIMATED' | 'UNATTRIBUTED' | 'UNSUPPORTED' | string
export type TrafficPeriod = 'day' | 'week' | 'month' | 'total'
export type TrafficHistoryResolution = 'hour' | 'day'
export type TrafficSourceScope = 'HOST_TRAFFIC' | 'NETWORK_TOTAL' | 'DEVICE_ACCOUNTING' | string
export type TrafficMeasurementScope = 'HOST_TRAFFIC' | 'NETWORK_TOTAL' | 'DEVICE' | 'UNATTRIBUTED' | string
export type TrafficSourceStatus = 'ACTIVE' | 'UNAVAILABLE' | 'UNSUPPORTED' | string

export interface TrafficTimeWindow {
  from: string
  toInclusive: string
}

export interface TrafficUsageTotals {
  valueKind: TrafficValueKind
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
  lastMeasuredAt?: string
  stale: boolean
  detail?: string
}

export interface TrafficUsageSummary {
  generatedAt: string
  period: TrafficPeriod | string
  window: TrafficTimeWindow
  hostTraffic: TrafficUsageTotals
  networkTotal: TrafficUsageTotals
  perDevice: TrafficUsageTotals
  unattributed: TrafficUsageTotals
}

export interface TrafficScopeRate {
  scope: TrafficSourceScope
  valueKind: TrafficValueKind
  uploadBytesPerSecond?: number
  downloadBytesPerSecond?: number
  stale: boolean
  detail?: string
  sourceIds: string[]
}

export interface TrafficRate {
  sourceId: string
  entityId: string
  scope: TrafficMeasurementScope
  deviceId?: string
  valueKind: TrafficValueKind
  confidence: string
  uploadBytesPerSecond?: number
  downloadBytesPerSecond?: number
  intervalStart: string
  intervalEnd: string
  durationNanos: number
  computedAt: string
  stale: boolean
}

export interface TrafficRatesResponse {
  generatedAt: string
  staleAfterSeconds: number
  scopes: TrafficScopeRate[]
  entities: TrafficRate[]
}

export interface TrafficDeviceUsage {
  deviceId: string
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
  lastMeasuredAt?: string
  attributionMethod?: string
  confidence?: string
  sourceId?: string
}

export interface TrafficDeviceUsageListResponse {
  generatedAt: string
  period: TrafficPeriod
  window: TrafficTimeWindow
  sort: 'total' | 'upload' | 'download'
  limit: number
  count: number
  devices: TrafficDeviceUsage[]
}

export interface TrafficDeviceUsageDetail {
  deviceId: string
  period: TrafficPeriod
  window: TrafficTimeWindow
  valueKind: TrafficValueKind
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
  lastMeasuredAt?: string
  stale: boolean
  attributionMethod?: string
  confidence?: string
  detail?: string
}

export interface TrafficHistoryBucket {
  bucketStart: string
  valueKind: TrafficValueKind
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
}

export interface TrafficHistoryResponse {
  generatedAt: string
  resolution: TrafficHistoryResolution
  window: TrafficTimeWindow
  scope: TrafficMeasurementScope
  deviceId?: string
  valueKind: TrafficValueKind
  detail?: string
  bucketCount: number
  buckets: TrafficHistoryBucket[]
}

export interface TrafficUnattributedBreakdown {
  key: string
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
}

export interface TrafficUnattributedResponse {
  generatedAt: string
  period: TrafficPeriod
  window: TrafficTimeWindow
  valueKind: TrafficValueKind
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
  lastMeasuredAt?: string
  stale: boolean
  detail?: string
  byReason: TrafficUnattributedBreakdown[]
  bySource: TrafficUnattributedBreakdown[]
}

export interface TrafficSourceCapabilities {
  perDevice: boolean
  directional: boolean
  ipv6: boolean
  cumulativeCounters: boolean
  requiresElevatedPrivileges: boolean
}

export interface TrafficSourceHealth {
  status: TrafficSourceStatus
  detail?: string
  lastAttemptAt: string
  lastSuccessAt?: string
}

export interface TrafficSource {
  sourceId: string
  type: string
  scope: TrafficSourceScope
  displayName: string
  platform?: string
  description?: string
  capabilities: TrafficSourceCapabilities
  health: TrafficSourceHealth
  firstSeenAt: string
  lastSeenAt: string
}

export interface TrafficSourcesResponse {
  generatedAt: string
  count: number
  sources: TrafficSource[]
}

export type NetworkAccountingCapabilityStatus = 'SUPPORTED' | 'PARTIAL' | 'UNSUPPORTED' | 'UNCONFIGURED' | 'UNAVAILABLE'
export type TrafficCoverageStatus = 'COMPLETE' | 'PARTIAL' | 'UNSUPPORTED' | 'UNCONFIGURED' | 'TEMPORARILY_UNAVAILABLE'
export interface TrafficMeasurementDomain {
  domainId: string
  networkId: string
  segmentId: string
  sourceId: string
  observationPoint: string
  addressScopes: string[]
  direction: string
  measurementScope: TrafficSourceScope
  downstreamBehindNat: boolean
  identityCorrelatable: boolean
}
export interface TrafficCoverageGap {
  reason: string
  segmentId?: string
  sourceId?: string
  detail: string
}
export interface TrafficDomainOverlap {
  firstDomainId: string
  secondDomainId: string
  reason: string
}
export interface TrafficCoverageResponse {
  assessedAt: string
  capabilityStatus: NetworkAccountingCapabilityStatus
  coverageStatus: TrafficCoverageStatus
  domains: TrafficMeasurementDomain[]
  gaps: TrafficCoverageGap[]
  overlaps: TrafficDomainOverlap[]
}

export interface TrafficReconciliationResponse {
  generatedAt: string
  fromInclusive: string
  toInclusive: string
  comparable: boolean
  aggregate: TrafficUsageTotals
  attributed: TrafficUsageTotals
  unattributed: TrafficUsageTotals
  uploadDifference?: number
  downloadDifference?: number
  measuredCoverage?: number
  sourceIds: string[]
  detail: string
}

export interface TrafficComparisonScope {
  scope: TrafficMeasurementScope
  currentAvailable: boolean
  previousAvailable: boolean
  currentUploadBytes?: number
  currentDownloadBytes?: number
  currentMeasurementCount: number
  previousUploadBytes?: number
  previousDownloadBytes?: number
  previousMeasurementCount: number
  uploadDifference?: number
  downloadDifference?: number
  uploadPercentageChange?: number
  downloadPercentageChange?: number
  detail?: string
}

export interface TrafficPeriodComparisonResponse {
  generatedAt: string
  period: TrafficPeriod | string
  timezone: string
  currentWindow: TrafficTimeWindow
  previousWindow: TrafficTimeWindow
  scopes: TrafficComparisonScope[]
}

export interface TrafficConfidenceBucket {
  category: string
  confidence?: string
  unattributed: boolean
  uploadBytes?: number
  downloadBytes?: number
  measurementCount: number
}

export interface TrafficConfidenceDistributionResponse {
  generatedAt: string
  period: TrafficPeriod | string
  window: TrafficTimeWindow
  available: boolean
  availability: 'NO_MEASUREMENTS' | 'MEASURED_ZERO_BYTES' | 'ATTRIBUTION_UNAVAILABLE' | 'VALID' | string
  detail?: string
  buckets: TrafficConfidenceBucket[]
}

export interface TrafficAttributionDecisionResponse {
  measurementKey: string
  sourceId: string
  sourceReportedDeviceId?: string
  resolvedDeviceId?: string
  confidence: string
  reason?: string
  evidence: string
  evidenceAt: string
  networkId: string
  segmentId: string
  decidedAt: string
}

export interface TrafficSourceSelectionRejection {
  sourceId: string
  reason: string
}

export interface TrafficSourceSelectionDecisionResponse {
  domainId: string
  direction: string
  selectedSourceId?: string
  selectionReason: string
  validFrom: string
  validUntil: string
  rejectedSources: TrafficSourceSelectionRejection[]
  decidedAt: string
  decisionId?: number
}

export interface TrafficAuditPageResponse<T> {
  items: T[]
  page: number
  pageSize: number
  hasMore: boolean
  snapshotAt: string
}
