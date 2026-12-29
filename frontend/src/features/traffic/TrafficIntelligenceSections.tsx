import { useEffect, useState, type ReactNode } from 'react'
import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import { Cell, Legend, Pie, PieChart, ResponsiveContainer, Tooltip } from 'recharts'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { trafficComparisonQuery, trafficConfidenceDistributionQuery, trafficCoverageQuery, trafficDeviceUsageQuery, trafficDevicesQuery, trafficHistoryQuery, trafficAttributionPageQuery, trafficSourceSelectionPageQuery, trafficSourceSelectionDecisionQuery } from '../../lib/api/queries'
import { formatBytes, formatTime } from '../../lib/utils/format'
import type { TrafficAttributionDecisionResponse, TrafficConfidenceBucket, TrafficConfidenceDistributionResponse, TrafficDeviceUsageDetail, TrafficPeriodComparisonResponse, TrafficSourceSelectionDecisionResponse } from '../../types/api'
import TrafficHistoryChart from './TrafficHistoryChart'

type Period = 'day' | 'week' | 'month'
const COLORS: Record<string, string> = { VERIFIED: '#55d6a0', HIGH_CONFIDENCE: '#70b7ff', LOW_CONFIDENCE: '#e6bb68', AMBIGUOUS: '#d98a6b', UNATTRIBUTED: '#cf9d55', UNAVAILABLE: '#718198' }

export default function TrafficIntelligenceSections() {
  const comparisons = { day: useQuery(trafficComparisonQuery('day')), week: useQuery(trafficComparisonQuery('week')), month: useQuery(trafficComparisonQuery('month')) }
  const confidence = useQuery(trafficConfidenceDistributionQuery('day'))
  const coverage = useQuery(trafficCoverageQuery())
  const [auditDomain, setAuditDomain] = useState('')
  const domain = auditDomain || coverage.data?.domains[0]?.domainId || ''
  return <>
    <Panel title="Historical comparisons" eyebrow="CURRENT WINDOW VS PREVIOUS EQUIVALENT WINDOW">
      <p className="traffic-muted">Traffic changes are neutral indicators. Windows and timezone are supplied by the measurement API.</p>
      <div className="traffic-period-grid">{(['day', 'week', 'month'] as const).map((period) => <ComparisonCard key={period} period={period} query={comparisons[period]} />)}</div>
    </Panel>
    <Panel title="Attribution confidence" eyebrow="MEASURED VOLUME BY EXISTING CLASSIFICATION"><ConfidenceDistribution query={confidence} /></Panel>
    <DeviceHistory />
    <Panel title="Decision audit history" eyebrow="ATTRIBUTION AND SOURCE SELECTION PROVENANCE"><AuditPanelV2 domains={(coverage.data?.domains ?? []).map((item) => item.domainId)} selectedDomain={domain} onDomainChange={setAuditDomain} /></Panel>
  </>
}

function Query<T>({ query, loading, error, children }: { query: UseQueryResult<T>; loading: string; error: string; children: (data: T) => ReactNode }) {
  if (query.isPending) return <LoadingState label={loading} />
  if (query.isError) return <ErrorState title={error} detail="The traffic API could not retrieve this information." onRetry={() => void query.refetch()} />
  return <>{children(query.data)}</>
}

function ComparisonCard({ period, query }: { period: Period; query: UseQueryResult<TrafficPeriodComparisonResponse> }) {
  const label = period === 'day' ? 'Today vs previous day' : period === 'week' ? 'This week vs previous week' : 'This month vs previous month'
  return <article className="traffic-period-card"><h3>{label}</h3><Query query={query} loading="Loading comparison" error="Comparison unavailable">{(data) => { const scope = data.scopes.find((item) => item.scope === 'NETWORK_TOTAL') ?? data.scopes.find((item) => item.scope === 'HOST_TRAFFIC') ?? data.scopes[0]; return !scope || !scope.currentAvailable || !scope.previousAvailable ? <EmptyState title="Comparison unavailable" detail={scope?.detail ?? 'One or both windows do not have sufficient measured data.'} /> : <><p className="traffic-muted">{data.timezone} · {formatTime(data.currentWindow.from)} – {formatTime(data.currentWindow.toInclusive)}</p><ComparisonMetric label="Upload" current={scope.currentUploadBytes} difference={scope.uploadDifference} percentage={scope.uploadPercentageChange} /><ComparisonMetric label="Download" current={scope.currentDownloadBytes} difference={scope.downloadDifference} percentage={scope.downloadPercentageChange} /></> }}</Query></article>
}

function ComparisonMetric({ label, current, difference, percentage }: { label: string; current?: number; difference?: number; percentage?: number }) {
  const state = difference === undefined ? 'Unavailable' : difference === 0 ? 'Unchanged' : difference > 0 ? 'Increase' : 'Decrease'
  const differenceText = typeof difference === 'number' ? `${difference > 0 ? '+' : difference < 0 ? '-' : ''}${formatBytes(Math.abs(difference))}` : ''
  return <div className="traffic-comparison-metric"><div><span>{label}</span><strong>{formatBytes(current)}</strong></div><span className={`traffic-delta traffic-delta-${state.toLowerCase()}`}>{state}{difference === undefined ? '' : ` · ${differenceText}`} {percentage === undefined ? '(not available)' : `(${percentage > 0 ? '+' : ''}${percentage.toFixed(1)}%)`}</span></div>
}

function ConfidenceDistribution({ query }: { query: UseQueryResult<TrafficConfidenceDistributionResponse> }) {
  return <Query query={query} loading="Loading attribution distribution" error="Attribution distribution unavailable">{(data) => !data.available ? <EmptyState title="Attribution information unavailable" detail={data.detail ?? 'No confidence data is available for this period.'} /> : data.buckets.length === 0 ? <EmptyState title="No classified traffic" detail="No measured records were available for this period." /> : <div className="traffic-confidence-layout"><div className="traffic-confidence-chart"><ResponsiveContainer width="100%" height={240}><PieChart><Pie data={data.buckets} dataKey={(bucket: TrafficConfidenceBucket) => (bucket.uploadBytes ?? 0) + (bucket.downloadBytes ?? 0)} nameKey="category" outerRadius={82}><>{data.buckets.map((bucket) => <Cell key={bucket.category} fill={COLORS[bucket.category] ?? '#8da1b8'} />)}</></Pie><Tooltip formatter={(value) => formatBytes(Number(value))} /><Legend /></PieChart></ResponsiveContainer></div><div className="traffic-confidence-list">{data.buckets.map((bucket) => <div className="traffic-confidence-row" key={bucket.category}><div><span className="traffic-confidence-dot" style={{ background: COLORS[bucket.category] ?? '#8da1b8' }} /><strong>{bucket.category.replaceAll('_', ' ')}</strong>{bucket.unattributed && <span className="traffic-badge traffic-badge-unattributed">UNATTRIBUTED</span>}</div><span>{formatBytes((bucket.uploadBytes ?? 0) + (bucket.downloadBytes ?? 0))} · {bucket.measurementCount} records</span><small>↑ {formatBytes(bucket.uploadBytes)} · ↓ {formatBytes(bucket.downloadBytes)}</small></div>)}</div></div>}</Query>
}

function DeviceHistory() {
  const ranking = useQuery(trafficDevicesQuery('day', 10, 'total'))
  const [deviceId, setDeviceId] = useState(''), [period, setPeriod] = useState<Period>('day')
  const selected = deviceId || ranking.data?.devices[0]?.deviceId || ''
  const usage = useQuery(trafficDeviceUsageQuery(selected, period))
  const now = new Date()
  const from = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()))
  if (period === 'week') {
    const mondayOffset = (from.getUTCDay() + 6) % 7
    from.setUTCDate(from.getUTCDate() - mondayOffset)
  } else if (period === 'month') {
    from.setUTCDate(1)
  }
  const history = useQuery(trafficHistoryQuery({ resolution: 'day', deviceId: selected, from: from.toISOString(), to: now.toISOString() }))
  return <Panel title="Per-device historical usage" eyebrow="SELECTED DEVICE · UPLOAD AND DOWNLOAD SEPARATE"><Query query={ranking} loading="Loading devices" error="Device list unavailable">{(data) => data.devices.length === 0 ? <EmptyState title="No devices with measured usage" detail="Historical device usage is available only for attributed measurements." /> : <><div className="traffic-controls"><select aria-label="Historical usage device" value={selected} onChange={(event) => setDeviceId(event.target.value)}>{data.devices.map((device) => <option key={device.deviceId} value={device.deviceId}>{device.deviceId}</option>)}</select><select aria-label="Historical usage period" value={period} onChange={(event) => setPeriod(event.target.value as Period)}><option value="day">Today</option><option value="week">This week</option><option value="month">This month</option></select></div><Query query={usage} loading="Loading device usage" error="Device usage unavailable">{(detail: TrafficDeviceUsageDetail) => <div className="traffic-unattributed-totals"><div><span>Upload</span><strong>{formatBytes(detail.uploadBytes)}</strong></div><div><span>Download</span><strong>{formatBytes(detail.downloadBytes)}</strong></div><div><span>Records</span><strong>{detail.measurementCount}</strong></div></div>}</Query><Query query={history} loading="Loading device history" error="Device history unavailable">{(data) => data.buckets.length ? <TrafficHistoryChart buckets={data.buckets} resolution="day" /> : <EmptyState title="No device history" detail={data.detail ?? 'No measured device buckets exist for this period.'} />}</Query></>}</Query></Panel>
}

function AuditPanelV2({ domains, selectedDomain, onDomainChange }: { domains: string[]; selectedDomain: string; onDomainChange: (value: string) => void }) {
  const [attributionPage, setAttributionPage] = useState(1)
  const [attributionSnapshot, setAttributionSnapshot] = useState<string>()
  const [selectionPage, setSelectionPage] = useState(1)
  const [selectionSnapshot, setSelectionSnapshot] = useState<string>()
  const [detailId, setDetailId] = useState<number>()
  const attribution = useQuery(trafficAttributionPageQuery(attributionPage, 10, attributionSnapshot))
  const selection = useQuery(trafficSourceSelectionPageQuery(selectedDomain, selectionPage, 10, selectionSnapshot))
  const detail = useQuery(trafficSourceSelectionDecisionQuery(detailId))
  useEffect(() => { if (attribution.data && !attributionSnapshot) setAttributionSnapshot(attribution.data.snapshotAt) }, [attribution.data, attributionSnapshot])
  useEffect(() => { setSelectionPage(1); setSelectionSnapshot(undefined); setDetailId(undefined) }, [selectedDomain])
  useEffect(() => { if (selection.data && !selectionSnapshot) setSelectionSnapshot(selection.data.snapshotAt) }, [selection.data, selectionSnapshot])
  return <div className="traffic-audit-grid">
    <section><h3>Attribution decisions</h3><Query query={attribution} loading="Loading attribution audit" error="Attribution audit unavailable">{(page) => page.items.length ? <><div className="table-scroll"><table className="inventory-table traffic-table" aria-label="Attribution decision audit"><thead><tr><th>Measurement</th><th>Device</th><th>Confidence</th><th>Reason</th><th>Decided</th></tr></thead><tbody>{page.items.map((row) => <tr className="inventory-row" key={`${row.measurementKey}-${row.decidedAt}`}><td data-label="Measurement">{row.measurementKey}</td><td data-label="Device">{row.resolvedDeviceId ?? 'Unattributed'}</td><td data-label="Confidence">{row.confidence}</td><td data-label="Reason">{row.reason ?? row.evidence}</td><td data-label="Decided">{formatTime(row.decidedAt)}</td></tr>)}</tbody></table></div><AuditPager page={page.page} hasMore={page.hasMore} onPrevious={() => setAttributionPage((value) => Math.max(1, value - 1))} onNext={() => setAttributionPage((value) => value + 1)} /></> : <EmptyState title="No attribution decisions" detail="No attribution audit records are available." />}</Query></section>
    <section><div className="traffic-audit-heading"><h3>Source selection decisions</h3>{domains.length > 0 && <select aria-label="Audit domain" value={selectedDomain} onChange={(event) => onDomainChange(event.target.value)}>{domains.map((item) => <option key={item} value={item}>{item}</option>)}</select>}</div><Query query={selection} loading="Loading source selection audit" error="Source selection audit unavailable">{(page) => page.items.length ? <><div className="traffic-audit-list">{page.items.map((row) => <article className="traffic-audit-card" key={`${row.decisionId ?? row.domainId}-${row.decidedAt}`}><strong>{row.domainId} · {row.direction}</strong><span>Selected: {row.selectedSourceId ?? 'none'}</span><span>{row.selectionReason}</span>{row.rejectedSources.length > 0 && <small>Rejected: {row.rejectedSources.map((item) => `${item.sourceId} (${item.reason})`).join(', ')}</small>}<small>{formatTime(row.decidedAt)}</small>{row.decisionId && <button type="button" onClick={() => setDetailId(row.decisionId)}>View details</button>}</article>)}</div><AuditPager page={page.page} hasMore={page.hasMore} onPrevious={() => setSelectionPage((value) => Math.max(1, value - 1))} onNext={() => setSelectionPage((value) => value + 1)} />{detailId && <Query query={detail} loading="Loading decision details" error="Decision details unavailable">{(row) => <div className="traffic-audit-card"><strong>Decision detail #{row.decisionId}</strong><span>Domain: {row.domainId}</span><span>Selected: {row.selectedSourceId ?? 'none'}</span><span>{row.selectionReason}</span></div>}</Query>}</> : <EmptyState title="No source selection decisions" detail="No source-selection audit records are available for this domain." />}</Query></section>
  </div>
}

function AuditPager({ page, hasMore, onPrevious, onNext }: { page: number; hasMore: boolean; onPrevious: () => void; onNext: () => void }) {
  return <div className="traffic-audit-pager"><button type="button" disabled={page <= 1} onClick={onPrevious}>Previous</button><span>Page {page}</span><button type="button" disabled={!hasMore} onClick={onNext}>Next</button></div>
}

export function AuditPanel({ attribution, selection, domains, selectedDomain, onDomainChange }: { attribution: UseQueryResult<TrafficAttributionDecisionResponse[]>; selection: UseQueryResult<TrafficSourceSelectionDecisionResponse[]>; domains: string[]; selectedDomain: string; onDomainChange: (value: string) => void }) {
  return <div className="traffic-audit-grid"><section><h3>Attribution decisions</h3><Query query={attribution} loading="Loading attribution audit" error="Attribution audit unavailable">{(rows) => rows.length ? <div className="table-scroll"><table className="inventory-table traffic-table" aria-label="Attribution decision audit"><thead><tr><th>Measurement</th><th>Device</th><th>Confidence</th><th>Reason</th><th>Decided</th></tr></thead><tbody>{rows.map((row) => <tr className="inventory-row" key={`${row.measurementKey}-${row.decidedAt}`}><td data-label="Measurement">{row.measurementKey}</td><td data-label="Device">{row.resolvedDeviceId ?? 'Unattributed'}</td><td data-label="Confidence">{row.confidence}</td><td data-label="Reason">{row.reason ?? row.evidence}</td><td data-label="Decided">{formatTime(row.decidedAt)}</td></tr>)}</tbody></table></div> : <EmptyState title="No attribution decisions" detail="No attribution audit records are available." />}</Query></section><section><div className="traffic-audit-heading"><h3>Source selection decisions</h3>{domains.length > 0 && <select aria-label="Audit domain" value={selectedDomain} onChange={(event) => onDomainChange(event.target.value)}>{domains.map((item) => <option key={item} value={item}>{item}</option>)}</select>}</div><Query query={selection} loading="Loading source selection audit" error="Source selection audit unavailable">{(rows) => rows.length ? <div className="traffic-audit-list">{rows.map((row) => <article className="traffic-audit-card" key={`${row.domainId}-${row.direction}-${row.decidedAt}`}><strong>{row.domainId} · {row.direction}</strong><span>Selected: {row.selectedSourceId ?? 'none'}</span><span>{row.selectionReason}</span>{row.rejectedSources.length > 0 && <small>Rejected: {row.rejectedSources.map((item) => `${item.sourceId} (${item.reason})`).join(', ')}</small>}<small>{formatTime(row.decidedAt)}</small></article>)}</div> : <EmptyState title="No source selection decisions" detail="No source-selection audit records are available for this domain." />}</Query></section></div>
}
