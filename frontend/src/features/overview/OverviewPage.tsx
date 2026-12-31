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
import {
  diagnosticHistoryQuery,
  diagnosticsQuery,
  devicesQuery,
  gatewayQuery,
  healthHistoryQuery,
  healthQuery,
  interfacesQuery,
  isNotFoundError,
  subnetQuery,
  systemQuery,
} from '../../lib/api/queries'
import { useSnapshotFreshness } from '../../lib/hooks/useSnapshotFreshness'
import { cx, formatMetric, formatTime, severityRank } from '../../lib/utils/format'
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
  const healthFailed = health.isError && !health.data

  const latencyCard = health.isPending
    ? { value: '', helper: 'Awaiting health snapshot' }
    : healthFailed
      ? { value: 'Unavailable', helper: 'Health request failed' }
      : latencyMeasurement
        ? { value: formatMetric(latencyMeasurement.averageMillis, ' ms'), helper: `Target · ${latencyMeasurement.target}` }
        : { value: 'Not reported', helper: 'Not included in this snapshot' }
  const packetLossCard = health.isPending
    ? { value: '', helper: 'Awaiting health snapshot' }
    : healthFailed
      ? { value: 'Unavailable', helper: 'Health request failed' }
      : packetLossMeasurement
        ? {
            value: formatMetric(packetLossMeasurement.lossPercentage, '%'),
            helper: `${packetLossMeasurement.failedProbes} of ${packetLossMeasurement.totalProbes} probes failed`,
          }
        : { value: 'Not reported', helper: 'Not included in this snapshot' }

  const allNetworkPending = gateway.isPending && subnet.isPending && interfaces.isPending

  return (
    <div className="overview-page">
      {system.isError && (
        <div className="connection-alert">
          <div><Signal size={17} aria-hidden="true" /><span><strong>API connection unavailable.</strong> Dashboard panels will update when NetScope is reachable.</span></div>
          <button className="text-button" onClick={() => void system.refetch()}>Retry connection</button>
        </div>
      )}

      <section className="health-hero" aria-label="Network condition">
        <div className="hero-primary">
          <div className="hero-topline">
            <span className="hero-kicker"><Activity size={14} aria-hidden="true" /> NETWORK CONDITION</span>
            <HeroFreshness timestamp={health.data?.snapshotTimestamp} />
          </div>
          {health.data ? (
            <>
              {health.isError && (
                <p className="partial-warning hero-warning" role="alert">
                  Refreshing health data failed. Showing the most recently retrieved assessment.
                </p>
              )}
              <div className="hero-status-row">
                <div className="hero-status-icon"><Activity size={22} strokeWidth={2} aria-hidden="true" /></div>
                <div className="hero-status-copy">
                  <h2 id="health-heading">{health.data.assessmentExplanation || 'Network assessment ready'}</h2>
                  <div className="hero-status-meta"><StatusLabel value={health.data.overallStatus} /><span>{health.data.snapshotId ? `Snapshot #${health.data.snapshotId}` : 'Startup assessment'}</span></div>
                </div>
                <Link className="hero-link" to="/health" aria-label="Open network health"><ArrowUpRight size={19} aria-hidden="true" /></Link>
              </div>
            </>
          ) : health.isPending ? (
            <div>
              <h2 id="health-heading" className="sr-only">Latest network health</h2>
              <LoadingState label="Loading latest network health" />
            </div>
          ) : isNotFoundError(health.error) ? (
            <div className="hero-unavailable">
              <span className="hero-status-icon"><Activity size={21} aria-hidden="true" /></span>
              <div>
                <h2 id="health-heading">No health snapshot yet</h2>
                <p>Health checks run continuously while NetScope is running, so an assessment will appear after the next health check.</p>
              </div>
              <Link className="hero-link" to="/health" aria-label="Open network health"><ArrowUpRight size={19} aria-hidden="true" /></Link>
            </div>
          ) : (
            <div className="hero-unavailable">
              <span className="hero-status-icon"><Signal size={21} aria-hidden="true" /></span>
              <div>
                <h2 id="health-heading">Health data unavailable</h2>
                <p>The health request failed. This is an API failure, not a missing measurement.</p>
              </div>
              <button className="hero-retry" onClick={() => void health.refetch()} aria-label="Retry health request">Retry</button>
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
        <MetricCard label="Currently online" value={devices.isPending ? '' : devices.isError ? 'Unavailable' : onlineCount == null ? 'Unknown' : String(onlineCount)} helper={devices.isError ? 'Device list unavailable' : 'Based on latest device probes'} icon={Signal} tone="green" loading={devices.isPending} />
        <MetricCard label="Average latency" value={latencyCard.value} helper={latencyCard.helper} icon={Gauge} tone="amber" loading={health.isPending} />
        <MetricCard label="Packet loss" value={packetLossCard.value} helper={packetLossCard.helper} icon={Waypoints} tone="red" loading={health.isPending} />
      </section>

      <div className="overview-grid overview-grid-main">
        <Panel title="Network path" eyebrow="LOCAL TO EDGE" action={<Link className="panel-link" to="/devices">Device inventory <ArrowUpRight size={14} aria-hidden="true" /></Link>}>
          {allNetworkPending ? <LoadingState label="Reading network details" /> : (
            <div className="network-details">
              <NetworkDetail
                icon={Router}
                label="Default gateway"
                pending={gateway.isPending}
                value={gateway.data?.available ? gateway.data.ipAddress : undefined}
                note={gateway.isPending
                  ? 'Checking gateway information'
                  : gateway.isError
                    ? 'Gateway request failed'
                    : gateway.data?.interfaceName ? `via ${gateway.data.interfaceName}` : 'No gateway detected'}
              />
              <NetworkDetail
                icon={Network}
                label="Active interface"
                pending={interfaces.isPending}
                value={activeInterface?.displayName || activeInterface?.name}
                note={interfaces.isPending
                  ? 'Checking interface information'
                  : interfaces.isError
                    ? 'Interface request failed'
                    : activeInterface?.name ? `Interface ${activeInterface.name}` : 'No active interface detected'}
              />
              <NetworkDetail
                icon={Globe2}
                label="Local address"
                pending={subnet.isPending}
                value={subnet.data?.localIpAddress}
                note={subnet.isPending
                  ? 'Checking subnet information'
                  : subnet.isError
                    ? 'Subnet request failed'
                    : subnet.data?.interfaceName ? `On ${subnet.data.interfaceName}` : 'Local interface address'}
              />
              <NetworkDetail
                icon={Waypoints}
                label="Subnet"
                pending={subnet.isPending}
                value={subnet.data?.networkAddress && subnet.data?.prefixLength != null ? `${subnet.data.networkAddress}/${subnet.data.prefixLength}` : undefined}
                note={subnet.isPending
                  ? 'Checking subnet information'
                  : subnet.isError
                    ? 'Subnet request failed'
                    : subnet.data?.broadcastAddress ? `Broadcast ${subnet.data.broadcastAddress}` : 'Subnet not available'}
              />
            </div>
          )}
        </Panel>

        <Panel title="Network health" eyebrow="MEASUREMENTS" action={<Link className="panel-link" to="/health">Health details <ArrowUpRight size={14} aria-hidden="true" /></Link>}>
          <HealthPanel
            health={health}
            history={healthHistory.data?.snapshots}
            historyLoading={healthHistory.isPending}
            historyError={healthHistory.error}
            onRetryHealth={() => void health.refetch()}
            onRetryHistory={() => void healthHistory.refetch()}
          />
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

/** Live-updating snapshot age, isolated so the rest of Overview does not re-render on timer ticks. */
function HeroFreshness({ timestamp }: { timestamp?: string }) {
  const { age, stale } = useSnapshotFreshness(timestamp)
  if (!timestamp) return <span className="hero-updated">Awaiting health snapshot</span>
  return (
    <span className={cx('hero-updated', stale && 'is-stale')}>
      Recorded {formatTime(timestamp, { timeStyle: 'short' })} · Snapshot {age}
      {stale ? ' · Stale' : ''}
    </span>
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
  pending = false,
}: {
  icon: typeof Router
  label: string
  value?: string
  note: string
  pending?: boolean
}) {
  return (
    <div className="network-detail">
      <div className="detail-icon"><Icon size={16} strokeWidth={1.8} aria-hidden="true" /></div>
      <div className="detail-copy">
        <span>{label}</span>
        <strong>{pending ? 'Checking…' : value || 'Unavailable'}</strong>
        <small>{note}</small>
      </div>
    </div>
  )
}

function HealthPanel({
  health,
  history,
  historyLoading,
  historyError,
  onRetryHealth,
  onRetryHistory,
}: {
  health: UseQueryResult<HealthResponse, Error>
  history?: HealthResponse[]
  historyLoading: boolean
  historyError: Error | null
  onRetryHealth: () => void
  onRetryHistory: () => void
}) {
  const chartData = useMemo(() => (history ?? []).slice().reverse().map((snapshot) => ({
    time: formatTime(snapshot.snapshotTimestamp, { timeStyle: 'short' }),
    latency: snapshot.externalLatency?.averageMillis ?? snapshot.gatewayLatency?.averageMillis ?? null,
  })).filter((item) => item.latency != null), [history])

  // Latest health is never blocked by unrelated history loading or failure.
  if (health.isPending && !health.data) return <LoadingState label="Preparing health measurements" />
  if (health.isError && !health.data) {
    if (isNotFoundError(health.error)) {
      return <EmptyState title="No health snapshot" detail="Network health will appear after the first health assessment. Health checks run continuously while NetScope is running." />
    }
    return <ErrorState title="Health data unavailable" detail="The latest network assessment could not be retrieved." onRetry={onRetryHealth} />
  }

  const data = health.data
  const hasCurrentLatency = Boolean(data?.externalLatency || data?.gatewayLatency)
  return (
    <div className="health-panel-body">
      {health.isError && (
        <p className="partial-warning" role="alert">
          Refreshing health measurements failed. Showing the most recently retrieved values.
        </p>
      )}
      <div className="health-metric-strip">
        <div><span>Quality</span><StatusLabel value={data?.networkQuality} compact /></div>
        <div><span>Gateway loss</span><strong>{formatMetric(data?.gatewayPacketLoss?.lossPercentage, '%')}</strong></div>
        <div><span>DNS resolution</span><strong>{formatMetric(data?.dns?.resolutionLatency?.averageMillis, ' ms')}</strong></div>
      </div>
      <div className="chart-heading">
        <div>
          <h3 className="chart-title">Latency trend</h3>
          <small>Recent measured averages</small>
        </div>
        <span className="chart-unit" aria-hidden="true">ms</span>
      </div>
      {historyLoading ? (
        <LoadingState label="Loading latency history" />
      ) : chartData.length > 0 ? (
        <>
          <p id="overview-latency-chart-description" className="sr-only">
            Area chart of measured average latency in milliseconds from persisted health snapshots, oldest to newest.
            Snapshots without a latency measurement are not plotted or connected. Open Network health for the full
            history with an accessible data table.
          </p>
          <div
            className="latency-chart"
            role="img"
            aria-label={`Latency history with ${chartData.length} measured snapshots`}
            aria-describedby="overview-latency-chart-description"
          >
            <Suspense fallback={<div className="chart-loading" role="status">Loading chart…</div>}>
              <LatencyTrendChart data={chartData} />
            </Suspense>
          </div>
        </>
      ) : historyError ? (
        isNotFoundError(historyError) ? (
          <EmptyState title="No latency history yet" detail="Current health metrics are shown above. The API has no persisted latency history yet." />
        ) : (
          <ErrorState title="History unavailable" detail="Current health metrics are shown above. Historical measurements could not be retrieved." onRetry={onRetryHistory} />
        )
      ) : (
        <EmptyState
          title="No latency history yet"
          detail={hasCurrentLatency
            ? 'A measurement is available, but the API has no historical latency samples to chart.'
            : 'No latency measurement was included in the current snapshot, and the API has no historical samples to chart.'}
        />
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
  if (isPending && !report) return <Panel title="Sentinel" eyebrow="DIAGNOSTICS"><LoadingState label="Loading latest diagnostic report" /></Panel>
  if (!report && isNotFoundError(error)) {
    return <Panel title="Sentinel" eyebrow="DIAGNOSTICS"><EmptyState title="No report available" detail="Sentinel has not saved a diagnostic report yet." /></Panel>
  }
  if (!report && error) return <Panel title="Sentinel" eyebrow="DIAGNOSTICS"><ErrorState title="Report unavailable" detail="The latest Sentinel report could not be retrieved." onRetry={onRetry} /></Panel>

  const topFinding = report?.findings.slice().sort((a, b) => severityRank(b.severity) - severityRank(a.severity))[0]
  return (
    <Panel title="Sentinel" eyebrow="LATEST DIAGNOSTIC" action={<Link className="panel-link" to="/sentinel">All findings <ArrowUpRight size={14} aria-hidden="true" /></Link>}>
      {error && (
        <p className="partial-warning" role="alert">
          Refreshing the latest report failed. Showing the most recently retrieved diagnostics.
        </p>
      )}
      {report ? <div className="sentinel-content">
        <div className="sentinel-summary-row"><div className="sentinel-icon"><ShieldAlert size={19} aria-hidden="true" /></div><div><span>REPORT #{report.reportId}</span><small><Clock3 size={12} aria-hidden="true" /> {formatTime(report.reportTimestamp)}</small></div><strong className="finding-count">{report.findingCount}<small> FINDINGS</small></strong></div>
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
  if (isPending && !reports) return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><LoadingState label="Loading report history" /></Panel>
  if (!reports?.length) {
    if (isNotFoundError(error)) {
      return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><EmptyState title="No saved reports" detail="Diagnostic activity will appear here after Sentinel saves a report." /></Panel>
    }
    if (error) return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><ErrorState title="History unavailable" detail="Recent diagnostic reports could not be retrieved." onRetry={onRetry} /></Panel>
    return <Panel title="Recent activity" eyebrow="PERSISTED REPORTS"><EmptyState title="No report history" detail="Saved Sentinel reports will appear here." /></Panel>
  }

  return (
    <Panel title="Recent activity" eyebrow="PERSISTED REPORTS" action={<Link className="panel-link" to="/history">View history <ArrowUpRight size={14} aria-hidden="true" /></Link>}>
      {error && (
        <p className="partial-warning" role="alert">
          Refreshing recent activity failed. Showing the most recently retrieved reports.
        </p>
      )}
      <div className="activity-list">
        {reports.slice(0, 4).map((report) => {
          const highest = report.findings.slice().sort((a, b) => severityRank(b.severity) - severityRank(a.severity))[0]
          return (
            <Link className="activity-item" to={`/sentinel/${report.reportId}`} key={report.reportId}>
              <span className={`activity-marker ${highest ? `marker-${highest.severity.toLowerCase()}` : 'marker-info'}`}><Activity size={13} aria-hidden="true" /></span>
              <span className="activity-copy"><strong>{highest?.title ?? (report.findingCount ? `${report.findingCount} diagnostic findings` : 'Diagnostic assessment completed')}</strong><small>{report.summary}</small></span>
              <time dateTime={report.reportTimestamp}>{formatTime(report.reportTimestamp, { timeStyle: 'short' })}</time>
              <span className="sr-only">Open diagnostic report #{report.reportId}</span>
            </Link>
          )
        })}
      </div>
    </Panel>
  )
}
