import { useMemo, useRef, type KeyboardEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Activity, ArrowUpRight, ChevronDown, ShieldAlert } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { SeverityBadge } from '../../components/ui/SeverityBadge'
import { StatusLabel } from '../../components/ui/StatusLabel'
import {
  DEFAULT_HISTORY_LIMIT,
  diagnosticHistoryQuery,
  healthHistoryQuery,
  isNotFoundError,
} from '../../lib/api/queries'
import { highestSeverity } from '../../lib/diagnostics'
import { cx, formatTime } from '../../lib/utils/format'
import type {
  DiagnosticReportResponse,
  HealthResponse,
} from '../../types/api'
import {
  HISTORY_TABS,
  historyLimitOptions,
  parseHistoryLimit,
  parseHistoryTab,
  type HistoryTab,
} from './historyUrl'

type HistoryEntry =
  | { kind: 'health'; key: string; timestamp: string; snapshot: HealthResponse }
  | { kind: 'diagnostic'; key: string; timestamp: string; report: DiagnosticReportResponse }

const TABS: Array<{ id: HistoryTab; label: string }> = [
  { id: 'all', label: 'All history' },
  { id: 'health', label: 'Health history' },
  { id: 'diagnostics', label: 'Diagnostic history' },
]

function parseTime(value?: string): number {
  if (!value) return 0
  const parsed = new Date(value).getTime()
  return Number.isNaN(parsed) ? 0 : parsed
}

export function HistoryPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const limit = parseHistoryLimit(searchParams.get('limit'))
  const tab = parseHistoryTab(searchParams.get('tab'))

  // Both queries are keyed by the normalized limit. Switching tabs never
  // changes these keys, so no additional requests are made for tab changes.
  const healthHistory = useQuery(healthHistoryQuery(limit))
  const diagnosticHistory = useQuery(diagnosticHistoryQuery(limit))
  const tabRefs = useRef<Array<HTMLButtonElement | null>>([])

  const healthSnapshots = useMemo(() => healthHistory.data?.snapshots ?? [], [healthHistory.data?.snapshots])
  const reports = useMemo(() => diagnosticHistory.data?.reports ?? [], [diagnosticHistory.data?.reports])

  const entries = useMemo<HistoryEntry[]>(() => {
    const combined: HistoryEntry[] = [
      ...healthSnapshots.map((snapshot, index) => ({
        kind: 'health' as const,
        key: `health-${snapshot.snapshotId ?? `startup-${index}`}-${snapshot.snapshotTimestamp}`,
        timestamp: snapshot.snapshotTimestamp,
        snapshot,
      })),
      ...reports.map((report) => ({
        kind: 'diagnostic' as const,
        key: `diagnostic-${report.reportId}`,
        timestamp: report.reportTimestamp,
        report,
      })),
    ]
    return combined.sort((a, b) => parseTime(b.timestamp) - parseTime(a.timestamp))
  }, [healthSnapshots, reports])

  const healthError = healthHistory.isError && !isNotFoundError(healthHistory.error)
  const diagnosticError = diagnosticHistory.isError && !isNotFoundError(diagnosticHistory.error)

  const loading = tab === 'health'
    ? healthHistory.isPending
    : tab === 'diagnostics'
      ? diagnosticHistory.isPending
      : healthHistory.isPending || diagnosticHistory.isPending

  const visibleEntries = entries.filter((entry) => {
    if (tab === 'all') return true
    if (tab === 'health') return entry.kind === 'health'
    return entry.kind === 'diagnostic'
  })

  const activeError = tab === 'health'
    ? healthError
    : tab === 'diagnostics'
      ? diagnosticError
      : healthError && diagnosticError

  const counts: Record<HistoryTab, number> = {
    all: entries.length,
    health: healthSnapshots.length,
    diagnostics: reports.length,
  }

  function updateParams(next: { tab?: HistoryTab; limit?: number }) {
    const nextTab = next.tab ?? tab
    const nextLimit = next.limit ?? limit
    setSearchParams((current) => {
      const params = new URLSearchParams(current)
      if (nextTab === 'all') params.delete('tab')
      else params.set('tab', nextTab)
      if (nextLimit === DEFAULT_HISTORY_LIMIT) params.delete('limit')
      else params.set('limit', String(nextLimit))
      return params
    })
  }

  function selectTab(nextTab: HistoryTab) {
    if (nextTab === tab) return
    updateParams({ tab: nextTab })
  }

  function handleTabKeyDown(event: KeyboardEvent<HTMLButtonElement>, current: HistoryTab) {
    const currentIndex = HISTORY_TABS.indexOf(current)
    let nextIndex: number | undefined
    if (event.key === 'ArrowRight') nextIndex = (currentIndex + 1) % HISTORY_TABS.length
    else if (event.key === 'ArrowLeft') nextIndex = (currentIndex - 1 + HISTORY_TABS.length) % HISTORY_TABS.length
    else if (event.key === 'Home') nextIndex = 0
    else if (event.key === 'End') nextIndex = HISTORY_TABS.length - 1
    if (nextIndex === undefined) return
    event.preventDefault()
    const nextTab = HISTORY_TABS[nextIndex]
    tabRefs.current[nextIndex]?.focus()
    selectTab(nextTab)
  }

  const limitOptions = historyLimitOptions(limit).map((value) => ({
    value: String(value),
    label: `${value} per endpoint${value === DEFAULT_HISTORY_LIMIT ? ' (default)' : ''}`,
  }))

  const healthLimit = healthHistory.data?.limit ?? limit
  const diagnosticLimit = diagnosticHistory.data?.limit ?? limit
  const healthLoaded = healthHistory.data !== undefined
  const diagnosticLoaded = diagnosticHistory.data !== undefined
  const returnedParts: string[] = []
  if (healthLoaded && tab !== 'diagnostics') {
    returnedParts.push(`${healthSnapshots.length} of up to ${healthLimit} health snapshots`)
  }
  if (diagnosticLoaded && tab !== 'health') {
    returnedParts.push(`${reports.length} of up to ${diagnosticLimit} diagnostic reports`)
  }
  const returnedCounts = returnedParts.length > 0 ? `Returned ${returnedParts.join(' and ')}.` : null
  const healthBelowLimit = tab !== 'diagnostics' && healthLoaded && healthSnapshots.length < healthLimit
  const diagnosticBelowLimit = tab !== 'health' && diagnosticLoaded && reports.length < diagnosticLimit
  const fewerThanLimit = healthBelowLimit || diagnosticBelowLimit
  const fewerNote = tab === 'health'
    ? `Fewer health snapshots exist than the selected limit of ${limit}, so every snapshot returned by the API is shown.`
    : tab === 'diagnostics'
      ? `Fewer diagnostic reports exist than the selected limit of ${limit}, so every report returned by the API is shown.`
      : `Fewer records exist than the selected limit of ${limit} for at least one endpoint, so every record returned by the API is shown.`

  const emptyMessage = tab === 'health'
    ? {
        title: 'No health snapshots yet',
        detail: 'Persisted health snapshots will appear here after NetScope completes health assessments.',
      }
    : tab === 'diagnostics'
      ? {
          title: 'No diagnostic reports yet',
          detail: 'Sentinel runs once after the first completed monitoring cycle. Persisted reports will appear here after that.',
        }
      : {
          title: 'No history yet',
          detail: 'Persisted health snapshots and Sentinel diagnostic reports will appear here once they exist.',
        }

  return (
    <div className="page-stack">
      <Panel title="History timeline" eyebrow="PERSISTED HEALTH & DIAGNOSTICS">
        <div className="history-toolbar">
          <div className="history-tabs" role="tablist" aria-label="History filter">
            {TABS.map((item, index) => (
              <button
                key={item.id}
                ref={(node) => { tabRefs.current[index] = node }}
                id={`history-tab-${item.id}`}
                type="button"
                role="tab"
                aria-selected={tab === item.id}
                aria-controls="history-panel"
                tabIndex={tab === item.id ? 0 : -1}
                className={cx('history-tab', tab === item.id && 'is-active')}
                onClick={() => selectTab(item.id)}
                onKeyDown={(event) => handleTabKeyDown(event, item.id)}
              >
                <span>{item.label}</span>
                <span className="tab-count" aria-hidden="true">{counts[item.id]}</span>
              </button>
            ))}
          </div>

          <div className="filter-control history-limit-control">
            <label className="filter-label" htmlFor="history-limit">Records per endpoint</label>
            <div className="select-field">
              <select
                id="history-limit"
                value={String(limit)}
                aria-describedby="history-limit-hint"
                onChange={(event) => updateParams({ limit: Number(event.target.value) })}
              >
                {limitOptions.map((option) => (
                  <option key={option.value} value={option.value}>{option.label}</option>
                ))}
              </select>
              <ChevronDown size={14} aria-hidden="true" />
            </div>
          </div>
        </div>

        <p id="history-limit-hint" className="history-note">
          History is retrieved from the most recent bounded API results ({limit} health snapshots and {limit}{' '}
          diagnostic reports). The selected limit and tab are stored in the URL so views can be shared. These tabs
          filter records already retrieved; the API does not support date-range filters or arbitrary pagination.
        </p>

        {returnedCounts && (
          <div className="history-result-summary">
            <p>{returnedCounts}</p>
            {fewerThanLimit && <p className="history-fewer-note">{fewerNote}</p>}
          </div>
        )}

        <div id="history-panel" role="tabpanel" aria-labelledby={`history-tab-${tab}`}>
          {(healthError || diagnosticError) && (
            <div className="history-errors">
              {healthError && tab !== 'diagnostics' && (
                <ErrorState
                  title="Health history unavailable"
                  detail="Persisted health snapshots could not be retrieved."
                  onRetry={() => void healthHistory.refetch()}
                />
              )}
              {diagnosticError && tab !== 'health' && (
                <ErrorState
                  title="Diagnostic history unavailable"
                  detail="Persisted Sentinel reports could not be retrieved."
                  onRetry={() => void diagnosticHistory.refetch()}
                />
              )}
            </div>
          )}

          {visibleEntries.length === 0 && loading ? (
            <LoadingState label="Loading network history" />
          ) : visibleEntries.length === 0 ? (
            activeError ? null : <EmptyState title={emptyMessage.title} detail={emptyMessage.detail} />
          ) : (
            <>
              {loading && <LoadingState label="Loading remaining history" />}
              <ol className="history-list">
                {visibleEntries.map((entry) => (
                  <li key={entry.key}>
                    {entry.kind === 'health'
                      ? <HealthHistoryEntry snapshot={entry.snapshot} />
                      : <DiagnosticHistoryEntry report={entry.report} />}
                  </li>
                ))}
              </ol>
            </>
          )}
        </div>
      </Panel>
    </div>
  )
}

function HealthHistoryEntry({ snapshot }: { snapshot: HealthResponse }) {
  return (
    <article className="history-entry">
      <div className="history-entry-main">
        <div className="history-entry-title">
          <span className="activity-marker"><Activity size={13} aria-hidden="true" /></span>
          <div>
            <span className="history-kind">HEALTH SNAPSHOT</span>
            <strong>{snapshot.snapshotId ? `Snapshot #${snapshot.snapshotId}` : 'Startup health snapshot'}</strong>
          </div>
        </div>
        <time dateTime={snapshot.snapshotTimestamp}>{formatTime(snapshot.snapshotTimestamp)}</time>
      </div>
      <div className="history-entry-details">
        <StatusLabel value={snapshot.overallStatus} compact />
        <span className="history-detail-chip">
          <span>Quality</span>
          <StatusLabel value={snapshot.networkQuality} compact />
        </span>
        <span className="history-detail-chip">
          <span>Gateway</span>
          <StatusLabel value={snapshot.gatewayStatus} compact />
        </span>
        <Link className="panel-link history-entry-link" to="/health">
          Open health <ArrowUpRight size={13} aria-hidden="true" />
        </Link>
      </div>
    </article>
  )
}

function DiagnosticHistoryEntry({ report }: { report: DiagnosticReportResponse }) {
  const highest = highestSeverity(report.findings)
  return (
    <article className="history-entry">
      <div className="history-entry-main">
        <div className="history-entry-title">
          <span className="activity-marker"><ShieldAlert size={13} aria-hidden="true" /></span>
          <div>
            <span className="history-kind">DIAGNOSTIC REPORT</span>
            <strong>Report #{report.reportId}</strong>
          </div>
        </div>
        <time dateTime={report.reportTimestamp}>{formatTime(report.reportTimestamp)}</time>
      </div>
      <p className="history-entry-summary">{report.summary || 'No report summary was returned.'}</p>
      <div className="history-entry-details">
        <span className="history-detail-chip">
          <span>Findings</span>
          <strong>{report.findingCount}</strong>
        </span>
        {highest ? (
          <span className="history-detail-chip">
            <span>Highest severity</span>
            <SeverityBadge severity={highest} compact />
          </span>
        ) : (
          <span className="history-detail-chip"><span>No findings reported</span></span>
        )}
        <Link className="panel-link history-entry-link" to={`/sentinel/${report.reportId}`}>
          Open report <ArrowUpRight size={13} aria-hidden="true" />
        </Link>
      </div>
    </article>
  )
}
