import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, ArrowUpRight, Clock3 } from 'lucide-react'
import { Link, useParams } from 'react-router'
import { FindingCard } from '../../components/dashboard/FindingCard'
import { Panel } from '../../components/ui/Panel'
import { EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { SeverityBadge } from '../../components/ui/SeverityBadge'
import {
  diagnosticQuery,
  isNotFoundError,
} from '../../lib/api/queries'
import { countSeverities } from '../../lib/diagnostics'
import { formatTime } from '../../lib/utils/format'
import type { DiagnosticReportResponse } from '../../types/api'

export function SentinelDetailPage() {
  const { reportId } = useParams()
  const rawId = reportId ?? ''
  const parsedId = /^\d+$/.test(rawId) ? Number(rawId) : Number.NaN
  const isValidId = Number.isSafeInteger(parsedId) && parsedId > 0
  const query = useQuery({
    ...diagnosticQuery(isValidId ? parsedId : 0),
    enabled: isValidId,
  })

  return (
    <div className="page-stack">
      <div>
        <Link className="back-link back-link-inline" to="/sentinel">
          <ArrowLeft size={15} aria-hidden="true" /> Back to Sentinel
        </Link>
      </div>

      {!isValidId ? (
        <Panel title="Diagnostic report" eyebrow="SENTINEL REPORT">
          <EmptyState
            title="Invalid report ID"
            detail="Diagnostic report IDs must be positive whole numbers."
            action={
              <Link className="secondary-button" to="/sentinel">
                Return to Sentinel
              </Link>
            }
          />
        </Panel>
      ) : query.isPending ? (
        <Panel title={`Diagnostic report #${parsedId}`} eyebrow="SENTINEL REPORT">
          <LoadingState label={`Loading diagnostic report #${parsedId}`} />
        </Panel>
      ) : query.isError && !query.data ? (
        <Panel title={`Diagnostic report #${parsedId}`} eyebrow="SENTINEL REPORT">
          {isNotFoundError(query.error) ? (
            <EmptyState
              title="Report not found"
              detail={`No Sentinel diagnostic report with ID #${parsedId} was found. It may have been removed or the ID may be incorrect.`}
              action={
                <Link className="secondary-button" to="/sentinel">
                  Return to Sentinel
                </Link>
              }
            />
          ) : (
            <ErrorState
              title="Report unavailable"
              detail={`Sentinel diagnostic report #${parsedId} could not be retrieved.`}
              onRetry={() => void query.refetch()}
            />
          )}
        </Panel>
      ) : query.data ? (
        <ReportDetailPanel
          report={query.data}
          refreshFailed={query.isError}
        />
      ) : null}
    </div>
  )
}

function ReportDetailPanel({
  report,
  refreshFailed,
}: {
  report: DiagnosticReportResponse
  refreshFailed: boolean
}) {
  const findings = report.findings ?? []
  const counts = countSeverities(findings)
  return (
    <Panel
      title={`Report #${report.reportId}`}
      eyebrow="SENTINEL DIAGNOSTIC REPORT"
      action={
        <Link className="panel-link" to="/sentinel">
          All Sentinel reports <ArrowUpRight size={14} aria-hidden="true" />
        </Link>
      }
    >
      {refreshFailed && (
        <p className="partial-warning" role="alert">
          Refreshing this report failed. Showing the most recently retrieved details.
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
      <div className="report-severity-strip" aria-label="Severity summary">
        <SeverityBadge severity="CRITICAL" compact />
        <span>{counts.critical}</span>
        <SeverityBadge severity="WARNING" compact />
        <span>{counts.warning}</span>
        <SeverityBadge severity="INFO" compact />
        <span>{counts.info}</span>
        {counts.other > 0 && (
          <>
            <SeverityBadge severity="UNKNOWN" compact />
            <span>{counts.other}</span>
          </>
        )}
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
