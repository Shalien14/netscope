import type { DiagnosticFindingResponse } from '../../types/api'
import { cx } from '../../lib/utils/format'
import { ConfidenceIndicator } from '../ui/ConfidenceIndicator'
import { EvidenceList } from '../ui/EvidenceList'
import { SeverityBadge, severityTone } from '../ui/SeverityBadge'

export function FindingCard({ finding }: { finding: DiagnosticFindingResponse }) {
  const tone = severityTone(finding.severity)
  const evidence = finding.supportingEvidence ?? []
  const headingId = `finding-${(finding.id || 'unknown').replace(/[^a-zA-Z0-9_-]/g, '-')}`
  return (
    <article className={cx('finding-card', `finding-${tone}`)} aria-labelledby={headingId}>
      <div className="finding-card-top">
        <div className="finding-card-labels">
          <SeverityBadge severity={finding.severity} />
          <span className="category-label">{finding.category || 'UNCATEGORIZED'}</span>
        </div>
        <ConfidenceIndicator confidence={finding.confidence} />
      </div>
      <h3 id={headingId}>{finding.title || 'Untitled finding'}</h3>
      <p className="finding-explanation">{finding.explanation || 'No explanation was reported.'}</p>
      <div className="finding-action">
        <span>Recommended next action</span>
        <p>{finding.recommendedNextAction || 'No recommended action was reported.'}</p>
      </div>
      <div className="finding-evidence">
        <span>Supporting evidence ({evidence.length})</span>
        <EvidenceList evidence={evidence} />
      </div>
    </article>
  )
}
