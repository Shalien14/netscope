import type { DiagnosticEvidenceResponse } from '../../types/api'
import { formatTime } from '../../lib/utils/format'

export function EvidenceList({ evidence }: { evidence?: DiagnosticEvidenceResponse[] }) {
  const items = evidence ?? []
  if (items.length === 0) {
    return <p className="evidence-empty">No supporting evidence was reported for this finding.</p>
  }
  return (
    <ul className="evidence-list">
      {items.map((item, index) => (
        <li key={`${item.source}-${item.observedAt ?? 'no-time'}-${index}`} className="evidence-item">
          <div className="evidence-meta">
            <strong>{item.source || 'Unspecified source'}</strong>
            {item.observedAt && <time dateTime={item.observedAt}>{formatTime(item.observedAt)}</time>}
          </div>
          <p>{item.observation || 'No observation detail was reported.'}</p>
        </li>
      ))}
    </ul>
  )
}
