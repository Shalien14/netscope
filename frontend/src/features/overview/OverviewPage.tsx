import { lazy, Suspense, useMemo } from 'react'
import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import {
  Activity,
  ArrowUpRight,
  Clock3,
  Cpu,
  Globe2,
  Gauge,
  Network,
  Router,
  ShieldAlert,
  Signal,
  Waypoints,
} from 'lucide-react'
import { Link } from 'react-router'
import { MetricCard } from '../../components/dashboard/MetricCard'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { Panel } from '../../components/ui/Panel'
import { StatusLabel } from '../../components/ui/StatusLabel'
import { ApiRequestError } from '../../lib/api/client'
import {
  diagnosticHistoryQuery,
  diagnosticsQuery,
  devicesQuery,
  gatewayQuery,
  healthHistoryQuery,
  healthQuery,
  interfacesQuery,
  subnetQuery,
  systemQuery,
} from '../../lib/api/queries'
import { formatMetric, formatTime, severityRank } from '../../lib/utils/format'
import type { DiagnosticReportResponse, HealthResponse } from '../../types/api'

const LatencyTrendChart = lazy(() => import('./LatencyTrendChart'))

export function OverviewPage() {
  const system = useQuery(systemQuery())
  const interfaces = useQuery(interfacesQuery())
  const gateway = useQuery(gatewayQuery())
  const subnet = useQuery(subnetQuery())
  const devices = useQuery(devicesQuery())
  const health = useQuery(healthQuery())
  const healthHistory = useQuery(healthHistoryQuery())
  const diagnostics = useQuery(diagnosticsQuery())
  const diagnosticHistory = useQuery(diagnosticHistoryQuery())

  const activeInterface = useMemo(() => {
    const items = interfaces.data ?? []
    const preferredName = subnet.data?.interfaceName ?? gateway.data?.interfaceName
    return items.find((item) => item.name === preferredName && item.status === 'UP' && !item.loopback)
      ?? items.find((item) => item.status === 'UP' && !item.loopback)
  }, [gateway.data?.interfaceName, interfaces.data, subnet.data?.interfaceName])

  const onlineCount = devices.data?.filter((device) => device.monitoringStatus === 'ONLINE').length
  const latencyMeasurement = health.data?.externalLatency ?? health.data?.gatewayLatency
  const packetLossMeasurement = health.data?.externalPacketLoss ?? health.data?.gatewayPacketLoss
  const hasApiError = system.isError

  return (
    <div className="overview-page">
      {hasApiError && (
        <div className="connection-alert">
          <div><Signal size={17} /><span><strong>API connection unavailable.</strong> Dashboard panels will update when NetScope is reachable.</span></div>
          <button className="text-button" onClick={() => void system.refetch()}>Retry connection</button>
        </div>
      )}

      <section className="health-hero" aria-labelledby="health-heading">
        <div className="hero-primary">
          <div className="hero-topline"><span className="hero-kicker"><Activity size={14} /> NETWORK CONDITION</span><span className="hero-updated">{health.data ? `Updated ${formatTime(health.data.snapshotTimestamp, { timeStyle: 'short' })}` : 'Awaiting health snapshot'}</span></div>
          {health.isPending ? (
            <LoadingState label="Loading latest network health" />
          ) : health.isError ? (
            <div className="hero-unavailable">
              <span className="hero-status-icon"><Signal size={21} /></span>
              <div><h2 id="health-heading">Health data unavailable</h2><p>NetScope has not returned a current health assessment.</p></div>
              <button className="hero-retry" onClick={() => void health.refetch()} aria-label="Retry health request">Retry</button>
            </div>
          ) : (
            <div className="hero-status-row">
              <div className="hero-status-icon"><Activity size={22} strokeWidth={2} /></div>
              <div className="hero-status-copy">
                <h2 id="health-heading">{health.data.assessmentExplanation || 'Network assessment ready'}</h2>
                <div className="hero-status-meta"><StatusLabel value={health.data.overallStatus} /><span>{health.data.snapshotId ? `Snapshot #${health.data.snapshotId}` : 'Startup assessment'}</span></div>
              </div>
              <Link className="hero-link" to="/health" aria-label="Open network health"><ArrowUpRight size={19} /></Link>
            </div>
          )}
        </div>
        <div className="hero-breakdown">
          <HealthSignal label="Gateway" value={health.data?.gatewayStatus} />
          <HealthSignal label="Internet" value={health.data?.externalConnectivityStatus} />
          <HealthSignal label="DNS" value={health.data?.dnsStatus} />
        </div>
      </section>

      <section className="metrics-grid" aria-label="Network summary">
        <MetricCard label="Discovered devices" value={devices.isPending ? '' : devices.isError ? 'Unavailable' : String(devices.data.length)} helper={devices.isError ? 'Device list unavailable' : 'Known on this network'} icon={Cpu} tone="blue" loading={devices.isPending} />
        <MetricCard label="Currently online" value={devices.isPending ? '' : devices.isError ? 'Unavailable' : onlineCount == null ? 'Unknown' : String(onlineCount)} helper="Based on latest device probes" icon={Signal} tone="green" loading={devices.isPending} />
        <MetricCard label="Average latency" value={health.isPending ? '' : formatMetric(latencyMeasurement?.averageMillis, ' ms')} helper={latencyMeasurement ? `Target · ${latencyMeasurement.target}` : 'No latency measurement'} icon={Gauge} tone="amber" loading={health.isPending} />
        <MetricCard label="Packet loss" value={health.isPending ? '' : formatMetric(packetLossMeasurement?.lossPercentage, '%')} helper={packetLossMeasurement ? `${packetLossMeasurement.failedProbes} of ${packetLossMeasurement.totalProbes} probes failed` : 'No packet-loss measurement'} icon={Waypoints} tone="red" loading={health.isPending} />
      </section>

      <div className="overview-grid overview-grid-main">
        <Panel title="Network path" eyebrow="LOCAL TO EDGE" action={<Link className="panel-link" to="/devices">Network details <ArrowUpRight size={14} /></Link>}>
          {gateway.isPending || subnet.isPending || interfaces.isPending ? <LoadingState label="Reading network details" /> : (
            <div className="network-details">
              <NetworkDetail icon={Router} label="Default gateway" value={gateway.data?.available ? gateway.data.ipAddress : undefined} note={gateway.data?.interfaceName ? `via ${gateway.data.interfaceName}` : gateway.isError ? 'Gateway data unavailable' : 'No gateway detected'} />
              <NetworkDetail icon={Network} label="Active interface" value={activeInterface?.displayName || activeInterface?.name} note={activeInterface?.name ? `Interface ${activeInterface.name}` : interfaces.isError ? 'Interface data unavailable' : 'No active interface detected'} />
              <NetworkDetail icon={Globe2} label="Local address" value={subnet.data?.localIpAddress} note={subnet.data?.interfaceName ? `On ${subnet.data.interfaceName}` : 'Local interface address'} />
              <NetworkDetail icon={Waypoints} label="Subnet" value={subnet.data?.networkAddress && subnet.data?.prefixLength != null ? `${subnet.data.networkAddress}/${subnet.data.prefixLength}` : undefined} note={subnet.data?.broadcastAddress ? `Broadcast ${subnet.data.broadcastAddress}` : 'Subnet not available'} />
            </div>
          )}
        </Panel>

        <Panel title="Network health" eyebrow="MEASUREMENTS" action={<Link className="panel-link" to="/health">Details <ArrowUpRight size={14} /></Link>}>
          <HealthPanel health={health} history={healthHistory.data?.snapshots} historyLoading={healthHistory.isPending} historyError={healthHistory.isError} onRetry={() => { void health.refetch(); void healthHistory.refetch() }} />
        </Panel>
      </div>

      <div className="overview-grid overview-grid-lower">
        <SentinelPanel report={diagnostics.data} isPending={diagnostics.isPending} error={diagnostics.error} onRetry={() => void diagnostics.refetch()} />
        <RecentActivityPanel reports={diagnosticHistory.data?.reports} isPending={diagnosticHistory.isPending} error={diagnosticHistory.error} onRetry={() => void diagnosticHistory.refetch()} />
      </div>

      <span className="sr-only" aria-live="polite">{system.data?.apiStatus === 'UP' ? 'NetScope API connected' : ''}</span>
    </div>
  )
}

function HealthSignal({ label, value }: { label: string; value?: string }) {
  return <div className="health-signal"><span>{label}</span><StatusLabel value={value} compact /></div>
}

function NetworkDetail({
  icon: Icon,
  label,
  value,
  note,
}: {
  icon: typeof Router
  label: string
  value?: string
  note: string
}) {
  return (
    <div className="network-detail">
      <div className="detail-icon"><Icon size={16} strokeWidth={1.8} aria-hidden="true" /></div>
      <div className="detail-copy"><span>{label}</span><strong>{value || 'Unavailable'}</strong><small>{note}</small></div>
    </div>
  )
}

function HealthPanel({
  health,
  history,
  historyLoading,
  historyError,
  onRetry,
}: {
  health: UseQueryResult<HealthResponse, Error>
  history?: HealthResponse[]
  historyLoading: boolean
  historyError: boolean
  onRetry: () => void
}) {
  const chartData = (history ?? []).slice().reverse().map((snapshot) => ({
    time: formatTime(snapshot.snapshotTimestamp, { timeStyle: 'short' }),
    latency: snapshot.externalLatency?.averageMillis ?? snapshot.gatewayLatency?.averageMillis ?? null,
  })).filter((item) => item.latency != null)

  if (health.isPending || historyLoading) return <LoadingState label="Preparing health measurements" />
  if (health.isError && !health.data) {
    if (health.error instanceof ApiRequestError && health.error.status === 404) {
      return <EmptyState title="No health snapshot" detail="Network health will appear after the first health assessment." />
    }
    return <ErrorState title="Health data unavailable" detail="The latest network assessment could not be retrieved." onRetry={onRetry} />
  }

  const data = health.data
  return (
    <div className="health-panel-body">
      <div className="health-metric-strip">
        <div><span>Quality</span><StatusLabel value={data?.networkQuality} compact /></div>
        <div><span>Gateway loss</span><strong>{formatMetric(data?.gatewayPacketLoss?.lossPercentage, '%')}</strong></div>
        <div><span>DNS resolution</span><strong>{formatMetric(data?.dns?.resolutionLatency?.averageMillis, ' ms')}</strong></div>
      </div>
      <div className="chart-heading"><div><span>Latency trend</span><small>Recent measured averages</small></div><span className="chart-unit">ms</span></div>
      {chartData.length > 0 ? (
        <div className="latency-chart" role="img" aria-label={`Latency history with ${chartData.length} measured snapshots`}>
          <Suspense fallback={<div className="chart-loading" role="status">Loading chart…</div>}>
            <LatencyTrendChart data={chartData} />
          </Suspense>
        </div>
      ) : historyError ? (
        <ErrorState title="History unavailable" detail="Current health metrics are shown above. Historical measurements could not be retrieved." onRetry={onRetry} />
      ) : (
        <EmptyState title="No latency history yet" detail={data?.externalLatency || data?.gatewayLatency ? 'A measurement is available, but the API has no historical latency samples to chart.' : 'Latency measurements will appear after a network health check.'} />
      )}
      {data?.assessmentConditions?.length ? <p className="health-note">{data.assessmentConditions[0]}</p> : null}
    </div>
  )
}

function SentinelPanel({
  report,
  isPending,
  error,
  onRetry,
}: {
  report?: DiagnosticReportResponse
  isPending: boolean
  error: Error | null
  onRetry: () => void
}) {
  if (isPending) return <Panel title="Sentinel" eyebrow="DIAGNOSTICS"><LoadingState label="Loading latest diagnostic report" /></Panel>
  if (!report && error instanceof ApiRequestError && error.status === 404) {
    return <Panel title="Sentinel" eyebrow="DIAGNOSTICS"><EmptyState title="No report available" detail="Sentinel has not saved a diagnostic report yet." /></Panel>
  }
  if (!report && error) return <Panel title="Sentinel" eyebrow="DIAGNOSTICS"><ErrorState title="Report unavailable" detail="The latest Sentinel report could not be retrieved." onRetry={onRetry} /></Panel>

  const topFinding = report?.findings.slice().sort((a, b) => severityRank(b.severity) - severityRank(a.severity))[0]
  return (
    <Panel title="Sentinel" eyebrow="LATEST DIAGNOSTIC" action={<Link className="panel-link" to="/sentinel">All findings <ArrowUpRight size={14} /></Link>}>
      {report ? <div className="sentinel-content">
        <div className="sentinel-summary-row"><div className="sentinel-icon"><ShieldAlert size={19} /></div><div><span>REPORT #{report.reportId}</span><small><Clock3 size={12} /> {formatTime(report.reportTimestamp)}</small></div><strong className="finding-count">{report.findingCount}<small> FINDINGS</small></strong></div>
        <p className="sentinel-report-summary">{report.summary}</p>
        {topFinding ? <div className={`finding-callout severity-${topFinding.severity.toLowerCase()}`}><div className="finding-callout-top"><StatusLabel value={topFinding.severity} compact /><span>{topFinding.category}</span></div><strong>{topFinding.title}</strong><p>{topFinding.explanation}</p></div> : <div className="sentinel-clear"><span className="clear-dot" />No actionable findings in this report</div>}
      </div> : null}
    </Panel>
  )
}

function RecentActivityPanel({
  reports,
  isPending,
  error,
  onRetry,
}: {
  reports?: DiagnosticReportResponse[]
  isPending: boolean
  error: Error | null
  onRetry: () => void
}) {
  if (isPending) return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><LoadingState label="Loading report history" /></Panel>
  if (!reports?.length && error instanceof ApiRequestError && error.status === 404) {
    return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><EmptyState title="No saved reports" detail="Diagnostic activity will appear here after Sentinel saves a report." /></Panel>
  }
  if (error) return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><ErrorState title="History unavailable" detail="Recent diagnostic reports could not be retrieved." onRetry={onRetry} /></Panel>

  return (
    <Panel title="Recent activity" eyebrow="PERSISTED REPORTS" action={<Link className="panel-link" to="/history">View history <ArrowUpRight size={14} /></Link>}>
      {reports?.length ? <div className="activity-list">
        {reports.slice(0, 4).map((report) => {
          const highest = report.findings.slice().sort((a, b) => severityRank(b.severity) - severityRank(a.severity))[0]
          return <Link className="activity-item" to="/history" key={report.reportId}>
            <span className={`activity-marker ${highest ? `marker-${highest.severity.toLowerCase()}` : 'marker-info'}`}><Activity size={13} /></span>
            <span className="activity-copy"><strong>{highest?.title ?? (report.findingCount ? `${report.findingCount} diagnostic findings` : 'Diagnostic assessment completed')}</strong><small>{report.summary}</small></span>
            <time>{formatTime(report.reportTimestamp, { timeStyle: 'short' })}</time>
          </Link>
        })}
      </div> : <EmptyState title="No report history" detail="Saved Sentinel reports will appear here." />}
    </Panel>
  )
}
