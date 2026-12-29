import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  ArrowUpRight,
  Clock3,
  Info,
  ShieldAlert,
  TriangleAlert,
} from 'lucide-react'
import { Link } from 'react-router'
import { FindingCard } from '../../components/dashboard/FindingCard'
import { MetricCard } from '../../components/dashboard/MetricCard'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { SeverityBadge } from '../../components/ui/SeverityBadge'
import {
  diagnosticHistoryQuery,
  diagnosticsQuery,
  isNotFoundError,
} from '../../lib/api/queries'
import { countSeverities, highestSeverity } from '../../lib/diagnostics'
import { formatTime } from '../../lib/utils/format'
import type { DiagnosticReportResponse } from '../../types/api'

export function SentinelPage() {
  const latest = useQuery(diagnosticsQuery())
  const history = useQuery(diagnosticHistoryQuery())

  return (
    <div className="page-stack">
      {latest.data && <FindingSummary report={latest.data} />}

      {latest.isPending ? (
        <Panel title="Latest report" eyebrow="SENTINEL DIAGNOSTICS">
          <LoadingState label="Loading latest diagnostic report" />
        </Panel>
      ) : latest.isError && !latest.data ? (
        <Panel title="Latest report" eyebrow="SENTINEL DIAGNOSTICS">
          {isNotFoundError(latest.error) ? (
            <EmptyState
              title="No diagnostic report available"
              detail="Sentinel runs once after the first completed monitoring cycle. No report has been persisted yet."
            />
          ) : (
            <ErrorState
              title="Diagnostic data unavailable"
              detail="The latest Sentinel diagnostic report could not be retrieved."
              onRetry={() => void latest.refetch()}
            />
          )}
        </Panel>
      ) : latest.data ? (
        <LatestReportPanel report={latest.data} refreshFailed={latest.isError} />
      ) : null}

      <RecentReportsPanel
        reports={history.data?.reports}
        limit={history.data?.limit}
        isPending={history.isPending}
        error={history.error}
        onRetry={() => void history.refetch()}
      />
    </div>
  )
}

function FindingSummary({ report }: { report: DiagnosticReportResponse }) {
  const counts = countSeverities(report.findings)
  return (
    <section className="metrics-grid" aria-label="Latest diagnostic finding summary">
      <MetricCard
        label="Total findings"
        value={String(report.findingCount)}
        helper={`Report #${report.reportId}`}
        icon={Activity}
        tone="blue"
      />
      <MetricCard
        label="Critical"
        value={String(counts.critical)}
        helper="Reported CRITICAL"
        icon={ShieldAlert}
        tone="red"
      />
      <MetricCard
        label="Warning"
        value={String(counts.warning)}
        helper="Reported WARNING"
        icon={TriangleAlert}
        tone="amber"
      />
      <MetricCard
        label="Informational"
        value={String(counts.info)}
        helper="Reported INFO"
        icon={Info}
        tone="blue"
      />
    </section>
  )
}

function LatestReportPanel({
  report,
  refreshFailed,
}: {
  report: DiagnosticReportResponse
  refreshFailed: boolean
}) {
  const findings = report.findings ?? []
  return (
    <Panel
      title="Latest report"
      eyebrow={`SENTINEL DIAGNOSTICS · REPORT #${report.reportId}`}
      action={
        <Link className="panel-link" to={`/sentinel/${report.reportId}`}>
          Open report details <ArrowUpRight size={14} aria-hidden="true" />
        </Link>
      }
    >
      {refreshFailed && (
        <p className="partial-warning" role="alert">
          Refreshing the latest report failed. Showing the most recently retrieved diagnostics.
        </p>
      )}
      <div className="report-summary">
        <div className="report-summary-meta">
          <Clock3 size={13} aria-hidden="true" />
          <time dateTime={report.reportTimestamp}>{formatTime(report.reportTimestamp)}</time>
          <span>·</span>
          <span>{report.findingCount} {report.findingCount === 1 ? 'finding' : 'findings'}</span>
        </div>
        <p>{report.summary || 'No report summary was returned.'}</p>
      </div>
      {findings.length === 0 ? (
        <EmptyState
          title="No findings in this report"
          detail="This Sentinel report contains no findings."
        />
      ) : (
        <div className="finding-list">
          {findings.map((finding) => <FindingCard key={finding.id} finding={finding} />)}
        </div>
      )}
    </Panel>
  )
}

function RecentReportsPanel({
  reports,
  limit,
  isPending,
  error,
  onRetry,
}: {
  reports?: DiagnosticReportResponse[]
  limit?: number
  isPending: boolean
  error: Error | null
  onRetry: () => void
}) {
  if (isPending) {
    return (
      <Panel title="Recent reports" eyebrow="PERSISTED DIAGNOSTICS">
        <LoadingState label="Loading diagnostic history" />
      </Panel>
    )
  }
  if ((!reports || reports.length === 0) && error && isNotFoundError(error)) {
    return (
      <Panel title="Recent reports" eyebrow="PERSISTED DIAGNOSTICS">
        <EmptyState
          title="No diagnostic history yet"
          detail="Persisted Sentinel reports will appear here after diagnostics run."
        />
      </Panel>
    )
  }
  if (error && !reports) {
    return (
      <Panel title="Recent reports" eyebrow="PERSISTED DIAGNOSTICS">
        <ErrorState
          title="Diagnostic history unavailable"
          detail="Recent Sentinel reports could not be retrieved."
          onRetry={onRetry}
        />
      </Panel>
    )
  }
  if (!reports || reports.length === 0) {
    return (
      <Panel title="Recent reports" eyebrow="PERSISTED DIAGNOSTICS">
        <EmptyState
          title="No diagnostic history yet"
          detail="Persisted Sentinel reports will appear here after diagnostics run."
        />
      </Panel>
    )
  }
  return (
    <Panel
      title="Recent reports"
      eyebrow={limit ? `PERSISTED DIAGNOSTICS · LIMIT ${limit}` : 'PERSISTED DIAGNOSTICS'}
    >
      {error && (
        <p className="partial-warning" role="alert">
          Refreshing recent reports failed. Showing the most recently retrieved reports.
        </p>
      )}
      <ul className="report-list">
        {reports.map((report) => {
          const highest = highestSeverity(report.findings)
          return (
            <li key={report.reportId}>
              <Link className="report-list-item" to={`/sentinel/${report.reportId}`}>
                <span className="activity-marker"><ShieldAlert size={13} aria-hidden="true" /></span>
                <span className="report-list-copy">
                  <strong>Report #{report.reportId}</strong>
                  <small>{report.summary || 'No report summary was returned.'}</small>
                </span>
                <span className="report-list-meta">
                  {highest ? <SeverityBadge severity={highest} compact /> : <span className="muted-note">No findings</span>}
                  <span>{report.findingCount} {report.findingCount === 1 ? 'finding' : 'findings'}</span>
                  <time dateTime={report.reportTimestamp}>{formatTime(report.reportTimestamp)}</time>
                </span>
                <ArrowUpRight size={14} aria-hidden="true" />
              </Link>
            </li>
          )
        })}
      </ul>
    </Panel>
  )
}
