import type { LucideIcon } from 'lucide-react'
import { cx } from '../../lib/utils/format'

export function MetricCard({
  label,
  value,
  helper,
  icon: Icon,
  tone = 'blue',
  loading = false,
}: {
  label: string
  value: string
  helper: string
  icon: LucideIcon
  tone?: 'blue' | 'green' | 'amber' | 'red'
  loading?: boolean
}) {
  return (
    <article className="metric-card">
      <div className={cx('metric-icon', `metric-${tone}`)}><Icon size={17} strokeWidth={1.8} aria-hidden="true" /></div>
      <p className="metric-label">{label}</p>
      {loading ? <div className="skeleton metric-value-skeleton" role="status" aria-label={`Loading ${label}`} /> : <p className="metric-value">{value}</p>}
      <p className="metric-helper">{helper}</p>
    </article>
  )
}
