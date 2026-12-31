import { lazy, Suspense, useMemo } from 'react'
import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import { Activity, ArrowUpRight, Info } from 'lucide-react'
import { Link } from 'react-router'
import { MeasurementCard, type MeasurementRow } from '../../components/dashboard/MeasurementCard'
import { SnapshotFreshness } from '../../components/dashboard/SnapshotFreshness'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { StatusLabel } from '../../components/ui/StatusLabel'
import {
  healthHistoryQuery,
  healthQuery,
  isNotFoundError,
} from '../../lib/api/queries'
import type { SnapshotFreshnessOptions } from '../../lib/hooks/useSnapshotFreshness'
import { formatMetric, formatTime } from '../../lib/utils/format'
import type {
  DnsHealthResponse,
  HealthHistoryResponse,
  HealthResponse,
  LatencyResponse,
  PacketLossResponse,
} from '../../types/api'
import type { LatencyChartPoint, PacketLossChartPoint } from './HealthHistoryCharts'
import { HealthHistoryTable } from './HealthHistoryTable'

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

export function HealthPage({ freshness }: { freshness?: SnapshotFreshnessOptions } = {}) {
  const health = useQuery(healthQuery())
  const history = useQuery(healthHistoryQuery())

  return (
    <div className="page-stack">
      {health.data ? (
        <ConnectivityOverview
          health={health.data}
          freshness={freshness}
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
            detail="NetScope has not persisted a health assessment yet. Health checks run continuously while the service is running, so a snapshot should appear after the next completed check."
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
              NetScope checks network health continuously while the service is running (default every 10 seconds). This
              page polls the latest persisted snapshot about every 5 seconds and shows its age. Device presence is
              monitored separately on the Devices page, about every 30 seconds.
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
  freshness,
  refreshFailed,
}: {
  health: HealthResponse
  freshness?: SnapshotFreshnessOptions
  refreshFailed: boolean
}) {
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
        <SnapshotFreshness
          timestamp={health.snapshotTimestamp}
          assessedAt={health.assessedAt}
          {...freshness}
        />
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
    <section className="measurement-grid" aria-labelledby="latest-measurements-heading">
      <h2 id="latest-measurements-heading" className="sr-only">Latest health measurements</h2>
      <MeasurementCard
        title="Gateway latency"
        target={health.gatewayLatency?.target}
        rows={latencyRows(health.gatewayLatency)}
        measuredAt={health.gatewayLatency?.measuredAt}
        available={Boolean(health.gatewayLatency)}
      />
      <MeasurementCard
        title="External TCP connect latency"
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
        title="External packet-loss diagnostic"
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

      <Panel title="External connectivity" eyebrow="TCP CONNECTIVITY">
        <div className="info-panel-body">
          <div className="inline-status"><span>Status</span><StatusLabel value={health.externalConnectivityStatus} /></div>
          <dl className="info-grid compact-info-grid">
            <div><dt>TCP connect target</dt><dd>{health.externalLatency?.target || 'Not reported'}</dd></div>
            <div><dt>Packet-loss diagnostic target</dt><dd>{health.externalPacketLoss?.target || 'Not reported'}</dd></div>
            <div><dt>TCP connect latency measured</dt><dd>{formatTimestamp(health.externalLatency?.measuredAt)}</dd></div>
            <div><dt>Packet-loss diagnostic measured</dt><dd>{formatTimestamp(health.externalPacketLoss?.measuredAt)}</dd></div>
          </dl>
          <p className="muted-note">
            External status and latency use TCP connections to the configured numeric targets on port 443. TCP connect
            latency is the time to establish the TCP connection, not ICMP round-trip time. Packet loss is a separate
            reachability diagnostic and is unavailable when no reachability responses are observed.
          </p>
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
          detail="Persisted snapshots appear after NetScope completes health assessments."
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
          <HealthHistoryTable latencyData={latencyData} packetLossData={packetLossData} />
        </>
      )}
    </Panel>
  )
}
