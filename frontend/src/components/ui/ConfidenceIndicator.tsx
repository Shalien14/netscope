import { cx } from '../../lib/utils/format'

const levelCounts: Record<string, number> = { LOW: 1, MEDIUM: 2, HIGH: 3 }

export function ConfidenceIndicator({ confidence }: { confidence?: string }) {
  const normalized = (confidence || '').toUpperCase()
  const level = normalized in levelCounts ? normalized : 'UNKNOWN'
  const activeBars = levelCounts[level] ?? 0
  return (
    <span className={cx('confidence', `confidence-${level.toLowerCase()}`)}>
      <span className="confidence-label">Confidence</span>
      <span className="confidence-bars" aria-hidden="true">
        {[1, 2, 3].map((bar) => (
          <span key={bar} className={cx('confidence-bar', bar <= activeBars && 'is-active')} />
        ))}
      </span>
      <span className="confidence-value">{level === 'UNKNOWN' ? (confidence || 'UNKNOWN') : level}</span>
    </span>
  )
}
