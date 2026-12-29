import { useState } from 'react'
import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import { ArrowDownRight, ArrowUpRight, Info, Radio } from 'lucide-react'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import {
  devicesQuery,
  trafficDevicesQuery,
  trafficCoverageQuery,
  trafficHistoryQuery,
  trafficRatesQuery,
  trafficSourcesQuery,
  trafficSummaryQuery,
  trafficReconciliationQuery,
  trafficUnattributedQuery,
} from '../../lib/api/queries'
import { formatBytes, formatRate, formatTime } from '../../lib/utils/format'
import type { ReactNode } from 'react'
import type {
  TrafficScopeRate,
  TrafficSource,
  TrafficCoverageResponse,
  TrafficUnattributedResponse,
  TrafficUsageSummary,
  TrafficUsageTotals,
} from '../../types/api'
import TrafficHistoryChart from './TrafficHistoryChart'
import TrafficIntelligenceSections from './TrafficIntelligenceSections'

type RankingPeriod = 'day' | 'week' | 'month'
type RankingSort = 'total' | 'upload' | 'download'
const labels: Record<string, string> = {
  HOST_TRAFFIC: 'Host traffic', NETWORK_TOTAL: 'Network total', DEVICE_ACCOUNTING: 'Per-device accounting',
  DEVICE: 'Per-device', UNATTRIBUTED: 'Unattributed',
}

function Kind({ kind, stale = false }: { kind: string; stale?: boolean }) {
  const tone = kind === 'MEASURED' ? 'measured' : kind === 'UNATTRIBUTED' ? 'unattributed' : kind === 'ESTIMATED' ? 'estimated' : 'unsupported'
  return <span className="traffic-badges"><span className={`traffic-badge traffic-badge-${tone}`}>{kind}</span>{stale && <span className="traffic-badge traffic-badge-stale">STALE</span>}</span>
}
function total(upload?: number, download?: number) { return upload === undefined && download === undefined ? undefined : (upload ?? 0) + (download ?? 0) }

export function TrafficPage() {
  const rates = useQuery(trafficRatesQuery())
  const day = useQuery(trafficSummaryQuery('day'))
  const week = useQuery(trafficSummaryQuery('week'))
  const month = useQuery(trafficSummaryQuery('month'))
  const [period, setPeriod] = useTrafficPeriod()
  const [sort, setSort] = useTrafficSort()
  const ranking = useQuery(trafficDevicesQuery(period, 10, sort))
  const inventory = useQuery(devicesQuery())
  const history = useQuery(trafficHistoryQuery({ resolution: 'hour' }))
  const unattributed = useQuery(trafficUnattributedQuery('day'))
  const sources = useQuery(trafficSourcesQuery())
  const coverage = useQuery(trafficCoverageQuery())
  const reconciliation = useQuery(trafficReconciliationQuery())
  const devices = new Map((inventory.data ?? []).map((device) => [device.id, device]))

  return <div className="page-stack traffic-page">
    <p className="health-limitation-note"><Info size={14} aria-hidden="true" /><span>Traffic values are read-only measurements from configured sources. Host interface counters describe this collector machine only, not every device on the LAN. Per-device values appear only when a reliable per-device source and time-bounded binding exist; ARP, ping, and monitoring never fabricate usage.</span></p>
    <Panel title="Current rates" eyebrow="LATEST MEASURED INTERVALS"><Query query={rates} loading="Loading current traffic rates" error="Current traffic rates unavailable">{(data) => <div className="traffic-rate-grid">{data.scopes.map((scope) => <RateCard key={scope.scope} scope={scope} />)}</div>}</Query></Panel>
    <section aria-labelledby="traffic-summaries-heading" className="traffic-period-section"><div className="traffic-section-heading"><p className="eyebrow">UTC CALENDAR WINDOWS</p><h2 id="traffic-summaries-heading">Traffic summaries</h2></div><div className="traffic-period-grid"><SummaryCard label="Today" query={day} /><SummaryCard label="This week" query={week} /><SummaryCard label="This month" query={month} /></div></section>
    <TrafficIntelligenceSections />
    <div className="traffic-two-column">
      <Panel title="Device ranking" eyebrow="MEASURED PER-DEVICE USAGE" action={<div className="traffic-controls"><select aria-label="Ranking period" value={period} onChange={(e) => setPeriod(e.target.value as RankingPeriod)}><option value="day">Today</option><option value="week">This week</option><option value="month">This month</option></select><select aria-label="Ranking sort" value={sort} onChange={(e) => setSort(e.target.value as RankingSort)}><option value="total">Total bytes</option><option value="upload">Upload bytes</option><option value="download">Download bytes</option></select></div>}>
        <Query query={ranking} loading="Loading per-device traffic" error="Per-device traffic unavailable">{(data) => data.devices.length ? <div className="table-scroll"><table className="inventory-table traffic-table" aria-label="Per-device traffic ranking"><thead><tr><th>Device</th><th>Upload</th><th>Download</th><th>Total</th><th>Attribution</th></tr></thead><tbody>{data.devices.map((usage) => { const device = devices.get(usage.deviceId); return <tr className="inventory-row" key={usage.deviceId}><td data-label="Device"><strong>{device?.hostname ?? 'Unnamed device'}</strong><span className="traffic-device-meta">{device?.ipAddresses?.join(', ') ?? usage.deviceId}</span></td><td data-label="Upload">{formatBytes(usage.uploadBytes)}</td><td data-label="Download">{formatBytes(usage.downloadBytes)}</td><td data-label="Total">{formatBytes(total(usage.uploadBytes, usage.downloadBytes))}</td><td data-label="Attribution">{(usage.attributionMethod ?? 'NONE').replaceAll('_', ' ')} · {usage.confidence ?? 'UNKNOWN'}</td></tr> })}</tbody></table></div> : <EmptyState title="No measured per-device traffic" detail="Only devices with actual per-device accounting intervals are ranked. Host interface counters cannot identify devices." />}</Query>
      </Panel>
      <Unattributed query={unattributed} />
    </div>
    <Panel title="Traffic history" eyebrow="UTC HOURLY ROLLUPS · LAST 24 HOURS"><Query query={history} loading="Loading traffic history" error="Traffic history unavailable">{(data) => data.buckets.length ? <><p className="traffic-muted">Gaps are absent buckets, not zero-filled values.</p><TrafficHistoryChart buckets={data.buckets} /><div className="table-scroll"><table className="inventory-table traffic-table" aria-label="Traffic history data"><thead><tr><th>Bucket (UTC)</th><th>Upload</th><th>Download</th><th>Intervals</th></tr></thead><tbody>{data.buckets.map((bucket) => <tr className="inventory-row" key={bucket.bucketStart}><td data-label="Bucket (UTC)">{formatTime(bucket.bucketStart)}</td><td data-label="Upload">{formatBytes(bucket.uploadBytes)}</td><td data-label="Download">{formatBytes(bucket.downloadBytes)}</td><td data-label="Intervals">{bucket.measurementCount}</td></tr>)}</tbody></table></div></> : <EmptyState title="No measured traffic history" detail={data.detail ?? 'No measured buckets exist for this range.'} />}</Query></Panel>
    <Panel title="Traffic sources" eyebrow="CAPABILITIES AND HEALTH"><Query query={sources} loading="Loading traffic sources" error="Traffic sources unavailable">{(data) => data.sources.length ? <div className="traffic-source-grid">{data.sources.map((source) => <SourceCard key={source.sourceId} source={source} />)}</div> : <EmptyState title="No traffic sources registered" detail="The collector has not reported a source yet. Host interface counters are supported on Linux and macOS; nftables per-device accounting requires explicit Linux configuration and privileges." />}</Query></Panel>
    <Panel title="Network measurement coverage" eyebrow="PER-DEVICE CAPABILITY AND DOMAIN COVERAGE">
      <Query query={coverage} loading="Assessing network coverage" error="Network coverage unavailable">
        {(data) => <CoverageAssessment data={data} />}
      </Query>
    </Panel>
    <Panel title="Traffic reconciliation" eyebrow="COMPATIBLE MEASUREMENT DOMAINS">
      <Query query={reconciliation} loading="Checking traffic reconciliation" error="Traffic reconciliation unavailable">
        {(data) => data.comparable ? <div className="traffic-summary-rows"><SummaryRow label="Aggregate measured" totals={data.aggregate} /><SummaryRow label="Device-attributed" totals={data.attributed} /><SummaryRow label="Unattributed" totals={data.unattributed} /><p className="traffic-muted">Coverage: {data.measuredCoverage === undefined ? 'unavailable' : `${(data.measuredCoverage * 100).toFixed(1)}%`} · Sources: {data.sourceIds.join(', ') || 'none'}</p><p className="traffic-muted">{data.detail}</p></div> : <EmptyState title="Reconciliation unavailable" detail={data.detail} />}
      </Query>
    </Panel>
  </div>
}

function CoverageAssessment({ data }: { data: TrafficCoverageResponse }) {
  const tone = data.coverageStatus === 'COMPLETE' ? 'measured'
    : data.coverageStatus === 'PARTIAL' || data.coverageStatus === 'TEMPORARILY_UNAVAILABLE' ? 'stale' : 'unsupported'
  return <div className="traffic-coverage" aria-live="polite">
    <div className="traffic-coverage-summary"><div><span>Capability</span><Kind kind={data.capabilityStatus} /></div><div><span>Coverage</span><span className={`traffic-badge traffic-badge-${tone}`}>{data.coverageStatus.replaceAll('_', ' ')}</span></div></div>
    {data.domains.length ? <div className="traffic-domain-grid">{data.domains.map((domain) => <article className="traffic-domain-card" key={domain.domainId}><h3>{domain.networkId} · {domain.segmentId}</h3><p>Source: {domain.sourceId}</p><p>Observation point: {domain.observationPoint}</p><p>Scope: {domain.measurementScope.replaceAll('_', ' ')} · {domain.direction}</p><p>Addresses: {domain.addressScopes.length ? domain.addressScopes.join(', ') : 'Not restricted by address'}</p>{domain.downstreamBehindNat && <p>Downstream behind NAT</p>}{!domain.identityCorrelatable && <p>Device identity correlation unavailable</p>}</article>)}</div> : <p className="traffic-muted">No measurement domains are configured. Interface counters alone do not establish per-device coverage.</p>}
    {data.gaps.length > 0 && <div className="traffic-coverage-gaps"><h3>Coverage gaps</h3><ul>{data.gaps.map((gap, index) => <li key={`${gap.reason}-${gap.segmentId ?? ''}-${gap.sourceId ?? ''}-${index}`}><strong>{gap.reason.replaceAll('_', ' ')}</strong><span>{gap.detail}</span></li>)}</ul></div>}
    {data.overlaps.length > 0 && <div className="traffic-coverage-gaps"><h3>Potentially overlapping sources</h3><ul>{data.overlaps.map((overlap) => <li key={`${overlap.firstDomainId}-${overlap.secondDomainId}`}><strong>{overlap.firstDomainId} · {overlap.secondDomainId}</strong><span>{overlap.reason}. Both sources remain visible; totals are not automatically combined.</span></li>)}</ul></div>}
  </div>
}

function useTrafficPeriod(): [RankingPeriod, (value: RankingPeriod) => void] { return useState<RankingPeriod>('day') }
function useTrafficSort(): [RankingSort, (value: RankingSort) => void] { return useState<RankingSort>('total') }

function Query<T>({ query, loading, error, children }: { query: UseQueryResult<T>; loading: string; error: string; children: (data: T) => ReactNode }) {
  if (query.isPending) return <LoadingState label={loading} />
  if (query.isError) return <ErrorState title={error} detail="The traffic API could not retrieve this information." onRetry={() => void query.refetch()} />
  return <>{children(query.data)}</>
}
function RateCard({ scope }: { scope: TrafficScopeRate }) { const unsupported = scope.valueKind === 'UNSUPPORTED'; return <article className="traffic-rate-card"><header><div><p className="traffic-card-kicker">{scope.scope.replaceAll('_', ' ')}</p><h3>{labels[scope.scope] ?? scope.scope}</h3></div><Kind kind={scope.valueKind} stale={scope.stale} /></header>{unsupported ? <p className="traffic-muted">{scope.detail ?? 'Unsupported: no source is available for this scope.'}</p> : <div className="traffic-rate-values"><div><span><ArrowUpRight size={13} aria-hidden="true" /> Upload</span><strong>{formatRate(scope.uploadBytesPerSecond)}</strong></div><div><span><ArrowDownRight size={13} aria-hidden="true" /> Download</span><strong>{formatRate(scope.downloadBytesPerSecond)}</strong></div></div>}<p className="traffic-source-list">{scope.sourceIds.length ? `Sources: ${scope.sourceIds.join(', ')}` : 'No source registered for this scope'}</p></article> }
function SummaryCard({ label, query }: { label: string; query: UseQueryResult<TrafficUsageSummary> }) { return <article className="traffic-period-card"><h3>{label}</h3><Query query={query} loading={`Loading ${label.toLowerCase()} traffic`} error={`${label} traffic unavailable`}>{(data) => <div className="traffic-summary-rows"><SummaryRow label="Host traffic" totals={data.hostTraffic} /><SummaryRow label="Per-device" totals={data.perDevice} /><SummaryRow label="Network total" totals={data.networkTotal} /><SummaryRow label="Unattributed" totals={data.unattributed} /></div>}</Query></article> }
function SummaryRow({ label, totals }: { label: string; totals: TrafficUsageTotals }) { const has = totals.measurementCount > 0 && totals.valueKind !== 'UNSUPPORTED'; return <div className="traffic-summary-row"><div className="traffic-summary-row-top"><span>{label}</span><Kind kind={totals.valueKind} stale={totals.stale} /></div>{has ? <div className="traffic-summary-values"><span>↑ {formatBytes(totals.uploadBytes)}</span><span>↓ {formatBytes(totals.downloadBytes)}</span></div> : <p className="traffic-muted">{totals.detail ?? 'No completed measurement interval in this period yet.'}</p>}</div> }
function Unattributed({ query }: { query: UseQueryResult<TrafficUnattributedResponse> }) { return <Panel title="Unattributed traffic" eyebrow="MEASURED BUT UNASSIGNED"><Query query={query} loading="Loading unattributed traffic" error="Unattributed traffic unavailable">{(data) => data.measurementCount ? <><Kind kind={data.valueKind} stale={data.stale} /><div className="traffic-unattributed-totals"><div><span>Upload</span><strong>{formatBytes(data.uploadBytes)}</strong></div><div><span>Download</span><strong>{formatBytes(data.downloadBytes)}</strong></div><div><span>Intervals</span><strong>{data.measurementCount}</strong></div></div><p className="traffic-muted">Unmatched bytes remain in this explicit bucket; they are never assigned to an arbitrary device.</p></> : <EmptyState title="No unattributed traffic" detail={data.detail ?? 'No measured bytes were left unassigned in this period.'} />}</Query></Panel> }
function SourceCard({ source }: { source: TrafficSource }) { return <article className="traffic-source-card"><header><div><p className="traffic-card-kicker">{labels[source.scope] ?? source.scope}</p><h3>{source.displayName}</h3></div><span className={`traffic-badge traffic-badge-${source.health.status === 'ACTIVE' ? 'measured' : source.health.status === 'UNAVAILABLE' ? 'stale' : 'unsupported'}`}>{source.health.status}</span></header>{source.description && <p className="traffic-muted">{source.description}</p>}{source.health.detail && <p className="traffic-source-detail">{source.health.detail}</p>}<dl className="traffic-capabilities"><div><dt>Per-device</dt><dd>{source.capabilities.perDevice ? 'Yes' : 'No'}</dd></div><div><dt>Directional</dt><dd>{source.capabilities.directional ? 'Yes' : 'No'}</dd></div><div><dt>Privileges</dt><dd>{source.capabilities.requiresElevatedPrivileges ? 'Required; never elevated automatically' : 'Not required'}</dd></div></dl><p className="traffic-footnote"><Radio size={12} aria-hidden="true" /> Last attempt {formatTime(source.health.lastAttemptAt)} · Last success {source.health.lastSuccessAt ? formatTime(source.health.lastSuccessAt) : 'never'}</p></article> }
