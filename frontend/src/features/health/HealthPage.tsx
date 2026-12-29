import { lazy, Suspense, useMemo } from 'react'
import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import { Activity, ArrowUpRight, Clock3, Info } from 'lucide-react'
import { Link } from 'react-router'
import { MeasurementCard, type MeasurementRow } from '../../components/dashboard/MeasurementCard'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { StatusLabel } from '../../components/ui/StatusLabel'
import {
  healthHistoryQuery,
  healthQuery,
  isNotFoundError,
} from '../../lib/api/queries'
import {
  cx,
  formatAge,
  formatMetric,
  formatTime,
  isStaleTimestamp,
} from '../../lib/utils/format'
import type {
  DnsHealthResponse,
  HealthHistoryResponse,
  HealthResponse,
  LatencyResponse,
  PacketLossResponse,
} from '../../types/api'
import type { LatencyChartPoint, PacketLossChartPoint } from './HealthHistoryCharts'

const HealthHistoryCharts = lazy(() => import('./HealthHistoryCharts'))

function latencyRows(latency?: LatencyResponse): MeasurementRow[] {
  if (!latency) return []
  return [
    { label: 'Minimum', value: formatMetric(latency.minimumMillis, ' ms') },
    { label: 'Average', value: formatMetric(latency.averageMillis, ' ms') },
    { label: 'Maximum', value: formatMetric(latency.maximumMillis, ' ms') },
    { label: 'Samples', value: String(latency.sampleCount) },
  ]
}

function packetLossRows(loss?: PacketLossResponse): MeasurementRow[] {
  if (!loss) return []
  return [
    { label: 'Packet loss', value: formatMetric(loss.lossPercentage, '%') },
    { label: 'Failed probes', value: `${loss.failedProbes} of ${loss.totalProbes}` },
    { label: 'Successful probes', value: String(loss.successfulProbes) },
  ]
}

function formatTimestamp(value?: string): string {
  return value ? formatTime(value) : 'Not reported'
}

export function HealthPage() {
  const health = useQuery(healthQuery())
  const history = useQuery(healthHistoryQuery())
  const now = Date.now()

  return (
    <div className="page-stack">
      {health.data ? (
        <ConnectivityOverview
          health={health.data}
          now={now}
          refreshFailed={health.isError}
        />
      ) : health.isPending ? (
        <Panel title="Connectivity overview" eyebrow="LATEST SNAPSHOT">
          <LoadingState label="Loading latest network health" />
        </Panel>
      ) : isNotFoundError(health.error) ? (
        <Panel title="Connectivity overview" eyebrow="LATEST SNAPSHOT">
          <EmptyState
            title="No health snapshot available"
            detail="NetScope has not persisted a health assessment yet. Health checks run during startup, so a snapshot should appear after the next service start."
          />
        </Panel>
      ) : (
        <Panel title="Connectivity overview" eyebrow="LATEST SNAPSHOT">
          <ErrorState
            title="Health data unavailable"
            detail="The latest network health snapshot could not be retrieved."
            onRetry={() => void health.refetch()}
          />
        </Panel>
      )}

      {health.data && (
        <>
          <p className="health-limitation-note">
            <Info size={14} aria-hidden="true" />
            <span>
              NetScope currently runs health assessments during application startup only. This page shows the latest
              persisted snapshot; it does not indicate continuous health monitoring.
            </span>
          </p>
          <QualityPanel health={health.data} />
          <MeasurementGrid health={health.data} />
          <HealthInfoPanels health={health.data} />
        </>
      )}

      <HealthHistorySection history={history} />
    </div>
  )
}

function ConnectivityOverview({
  health,
  now,
  refreshFailed,
}: {
  health: HealthResponse
  now: number
  refreshFailed: boolean
}) {
  const age = formatAge(health.snapshotTimestamp, now)
  const stale = isStaleTimestamp(health.snapshotTimestamp, now)
  return (
    <section className="health-hero" aria-labelledby="health-overview-heading">
      <div className="hero-primary">
        <div className="hero-topline">
          <span className="hero-kicker"><Activity size={14} aria-hidden="true" /> CONNECTIVITY OVERVIEW</span>
          <span className="hero-updated">
            {health.snapshotId ? `Snapshot #${health.snapshotId}` : 'Startup assessment'}
          </span>
        </div>
        <div className="hero-status-row">
          <div className="hero-status-icon"><Activity size={22} strokeWidth={2} aria-hidden="true" /></div>
          <div className="hero-status-copy">
            <h2 id="health-overview-heading">
              {health.assessmentExplanation || 'Network assessment ready'}
            </h2>
            <div className="hero-status-meta">
              <StatusLabel value={health.overallStatus} />
              <StatusLabel value={health.networkQuality} compact />
            </div>
          </div>
        </div>
        <div className={cx('snapshot-age-row', stale && 'is-stale')}>
          <span>
            <Clock3 size={13} aria-hidden="true" />
            Snapshot age: <strong>{age}</strong>
          </span>
          <span>
            Recorded <time dateTime={health.snapshotTimestamp}>{formatTime(health.snapshotTimestamp)}</time>
            {health.assessedAt ? ` · Assessed ${formatTime(health.assessedAt)}` : ''}
          </span>
        </div>
        {stale && (
          <p className="staleness-note" role="status">
            This health snapshot is more than 5 minutes old. Because NetScope assesses health only at startup, newer
            health data may not exist until the service restarts.
          </p>
        )}
        {refreshFailed && (
          <p className="partial-warning" role="alert">
            The latest refresh failed. Showing the most recently available health snapshot.
          </p>
        )}
      </div>
      <div className="hero-breakdown">
        <HealthSignal label="Gateway" value={health.gatewayStatus} />
        <HealthSignal label="External connectivity" value={health.externalConnectivityStatus} />
        <HealthSignal label="DNS" value={health.dnsStatus} />
      </div>
    </section>
  )
}

function HealthSignal({ label, value }: { label: string; value?: string }) {
  return (
    <div className="health-signal">
      <span>{label}</span>
      <StatusLabel value={value} compact />
    </div>
  )
}

function QualityPanel({ health }: { health: HealthResponse }) {
  const findings = health.qualityFindings ?? []
  const conditions = health.assessmentConditions ?? []
  const contributing = health.contributingMeasurements ?? []
  return (
    <Panel title="Network quality" eyebrow="ASSESSMENT">
      <div className="quality-summary">
        <div>
          <span>Overall health</span>
          <StatusLabel value={health.overallStatus} />
        </div>
        <div>
          <span>Network quality</span>
          <StatusLabel value={health.networkQuality} />
        </div>
        <div>
          <span>Assessed</span>
          <strong>{formatTimestamp(health.assessedAt)}</strong>
        </div>
      </div>
      <div className="quality-detail-grid">
        <div>
          <h3>Quality findings</h3>
          {findings.length > 0 ? (
            <ul className="detail-list">
              {findings.map((finding, index) => <li key={`${finding}-${index}`}>{finding}</li>)}
            </ul>
          ) : (
            <p className="muted-note">No quality findings were reported for this snapshot.</p>
          )}
        </div>
        <div>
          <h3>Assessment conditions</h3>
          {conditions.length > 0 ? (
            <ul className="detail-list">
              {conditions.map((condition, index) => <li key={`${condition}-${index}`}>{condition}</li>)}
            </ul>
          ) : (
            <p className="muted-note">No assessment conditions were reported.</p>
          )}
        </div>
        <div>
          <h3>Contributing measurements</h3>
          {contributing.length > 0 ? (
            <ul className="detail-list">
              {contributing.map((measurement, index) => <li key={`${measurement}-${index}`}>{measurement}</li>)}
            </ul>
          ) : (
            <p className="muted-note">No contributing measurements were listed.</p>
          )}
        </div>
      </div>
    </Panel>
  )
}

function MeasurementGrid({ health }: { health: HealthResponse }) {
  const dnsLatency = health.dns?.resolutionLatency ?? health.dnsLatency
  return (
    <section className="measurement-grid" aria-label="Latest health measurements">
      <MeasurementCard
        title="Gateway latency"
        target={health.gatewayLatency?.target}
        rows={latencyRows(health.gatewayLatency)}
        measuredAt={health.gatewayLatency?.measuredAt}
        available={Boolean(health.gatewayLatency)}
      />
      <MeasurementCard
        title="External latency"
        target={health.externalLatency?.target}
        rows={latencyRows(health.externalLatency)}
        measuredAt={health.externalLatency?.measuredAt}
        available={Boolean(health.externalLatency)}
      />
      <MeasurementCard
        title="DNS resolution latency"
        target={dnsLatency?.target}
        rows={latencyRows(dnsLatency)}
        measuredAt={dnsLatency?.measuredAt}
        available={Boolean(dnsLatency)}
      />
      <MeasurementCard
        title="Gateway packet loss"
        target={health.gatewayPacketLoss?.target}
        rows={packetLossRows(health.gatewayPacketLoss)}
        measuredAt={health.gatewayPacketLoss?.measuredAt}
        available={Boolean(health.gatewayPacketLoss)}
      />
      <MeasurementCard
        title="External packet loss"
        target={health.externalPacketLoss?.target}
        rows={packetLossRows(health.externalPacketLoss)}
        measuredAt={health.externalPacketLoss?.measuredAt}
        available={Boolean(health.externalPacketLoss)}
      />
    </section>
  )
}

function HealthInfoPanels({ health }: { health: HealthResponse }) {
  const dns = health.dns
  return (
    <div className="health-info-grid">
      <Panel title="Gateway" eyebrow="GATEWAY INFORMATION">
        <div className="info-panel-body">
          <div className="inline-status"><span>Status</span><StatusLabel value={health.gatewayStatus} /></div>
          <dl className="info-grid compact-info-grid">
            <div><dt>Latency target</dt><dd>{health.gatewayLatency?.target || 'Not reported'}</dd></div>
            <div><dt>Packet-loss target</dt><dd>{health.gatewayPacketLoss?.target || 'Not reported'}</dd></div>
            <div><dt>Latency measured</dt><dd>{formatTimestamp(health.gatewayLatency?.measuredAt)}</dd></div>
            <div><dt>Packet loss measured</dt><dd>{formatTimestamp(health.gatewayPacketLoss?.measuredAt)}</dd></div>
          </dl>
        </div>
      </Panel>

      <Panel title="External connectivity" eyebrow="INTERNET REACHABILITY">
        <div className="info-panel-body">
          <div className="inline-status"><span>Status</span><StatusLabel value={health.externalConnectivityStatus} /></div>
          <dl className="info-grid compact-info-grid">
            <div><dt>Latency target</dt><dd>{health.externalLatency?.target || 'Not reported'}</dd></div>
            <div><dt>Packet-loss target</dt><dd>{health.externalPacketLoss?.target || 'Not reported'}</dd></div>
            <div><dt>Latency measured</dt><dd>{formatTimestamp(health.externalLatency?.measuredAt)}</dd></div>
            <div><dt>Packet loss measured</dt><dd>{formatTimestamp(health.externalPacketLoss?.measuredAt)}</dd></div>
          </dl>
        </div>
      </Panel>

      <Panel title="DNS" eyebrow="RESOLUTION HEALTH">
        <DnsInfo dns={dns} dnsStatus={health.dnsStatus} dnsLatency={health.dnsLatency} />
      </Panel>
    </div>
  )
}

function DnsInfo({
  dns,
  dnsStatus,
  dnsLatency,
}: {
  dns?: DnsHealthResponse
  dnsStatus?: string
  dnsLatency?: LatencyResponse
}) {
  const failedHostnames = dns?.failedHostnames ?? []
  const resolution = dns?.resolutionLatency ?? dnsLatency
  if (!dns) {
    return (
      <div className="info-panel-body">
        <div className="inline-status"><span>Status</span><StatusLabel value={dnsStatus} /></div>
        <p className="muted-note">No DNS measurement detail was included in this health snapshot.</p>
      </div>
    )
  }
  return (
    <div className="info-panel-body">
      <div className="inline-status"><span>Status</span><StatusLabel value={dns.status ?? dnsStatus} /></div>
      <dl className="info-grid compact-info-grid">
        <div><dt>Successful queries</dt><dd>{dns.successfulQueries} of {dns.totalQueries}</dd></div>
        <div><dt>Failed queries</dt><dd>{dns.failedQueries}</dd></div>
        <div><dt>Resolution average</dt><dd>{formatMetric(resolution?.averageMillis, ' ms')}</dd></div>
        <div><dt>Measured</dt><dd>{formatTimestamp(dns.measuredAt ?? resolution?.measuredAt)}</dd></div>
      </dl>
      <div className="dns-failed">
        <span>Failed hostnames</span>
        {failedHostnames.length > 0 ? (
          <ul className="tag-list">
            {failedHostnames.map((hostname) => <li key={hostname} className="data-tag">{hostname}</li>)}
          </ul>
        ) : (
          <p className="muted-note">No failed hostnames were reported.</p>
        )}
      </div>
    </div>
  )
}

function HealthHistorySection({
  history,
}: {
  history: UseQueryResult<HealthHistoryResponse, Error>
}) {
  const { latencyData, packetLossData, snapshotCount } = useMemo(() => {
    const snapshots = history.data?.snapshots ?? []
    const ordered = snapshots.slice().reverse()
    const latency: LatencyChartPoint[] = []
    const loss: PacketLossChartPoint[] = []
    for (const snapshot of ordered) {
      const time = formatTime(snapshot.snapshotTimestamp, {
        month: 'short',
        day: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
      })
      const gatewayLatency = snapshot.gatewayLatency?.averageMillis ?? null
      const externalLatency = snapshot.externalLatency?.averageMillis ?? null
      if (gatewayLatency != null || externalLatency != null) {
        latency.push({
          time,
          timestamp: snapshot.snapshotTimestamp,
          gateway: gatewayLatency,
          external: externalLatency,
        })
      }
      const gatewayLoss = snapshot.gatewayPacketLoss?.lossPercentage ?? null
      const externalLoss = snapshot.externalPacketLoss?.lossPercentage ?? null
      if (gatewayLoss != null || externalLoss != null) {
        loss.push({
          time,
          timestamp: snapshot.snapshotTimestamp,
          gateway: gatewayLoss,
          external: externalLoss,
        })
      }
    }
    return { latencyData: latency, packetLossData: loss, snapshotCount: snapshots.length }
  }, [history.data?.snapshots])

  const noChartableData = latencyData.length === 0 && packetLossData.length === 0

  return (
    <Panel
      title="Health history"
      eyebrow={history.data ? `RECENT SNAPSHOTS · ${history.data.count} OF LIMIT ${history.data.limit}` : 'RECENT SNAPSHOTS'}
      action={<Link className="panel-link" to="/history">Open history <ArrowUpRight size={14} aria-hidden="true" /></Link>}
    >
      {history.isPending ? (
        <LoadingState label="Loading health history" />
      ) : history.isError && !history.data ? (
        isNotFoundError(history.error) ? (
          <EmptyState
            title="No health history yet"
            detail="Persisted snapshots appear after NetScope completes health assessments."
          />
        ) : (
          <ErrorState
            title="Health history unavailable"
            detail="The latest health snapshot remains visible above, but persisted history could not be retrieved."
            onRetry={() => void history.refetch()}
          />
        )
      ) : snapshotCount === 0 ? (
        <EmptyState
          title="No health history yet"
          detail="Persisted snapshots appear after NetScope completes health assessments. Health checks currently run only during startup."
        />
      ) : noChartableData ? (
        <EmptyState
          title="No chartable measurements yet"
          detail="Persisted health snapshots were returned, but none included latency or packet-loss measurements."
        />
      ) : (
        <>
          {history.isError && (
            <p className="partial-warning" role="alert">
              Refreshing health history failed. Showing the most recently retrieved snapshots.
            </p>
          )}
          <Suspense fallback={<div className="chart-loading" role="status">Loading charts…</div>}>
            <HealthHistoryCharts latencyData={latencyData} packetLossData={packetLossData} />
          </Suspense>
        </>
      )}
    </Panel>
  )
}
