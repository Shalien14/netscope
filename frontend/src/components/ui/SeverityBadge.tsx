import { CircleHelp, Info, ShieldAlert, TriangleAlert } from 'lucide-react'
import { cx } from '../../lib/utils/format'

export type SeverityTone = 'critical' | 'warning' | 'info' | 'unknown'

export function severityTone(severity?: string): SeverityTone {
  switch ((severity ?? '').toUpperCase()) {
    case 'CRITICAL': return 'critical'
    case 'WARNING': return 'warning'
    case 'INFO': return 'info'
    default: return 'unknown'
  }
}

const icons = {
  critical: ShieldAlert,
  warning: TriangleAlert,
  info: Info,
  unknown: CircleHelp,
}

export function SeverityBadge({ severity, compact = false }: { severity?: string; compact?: boolean }) {
  const tone = severityTone(severity)
  const Icon = icons[tone]
  const label = (severity || 'UNKNOWN').replaceAll('_', ' ')
  return (
    <span className={cx('severity-badge', `severity-${tone}`, compact && 'severity-compact')}>
      <Icon size={compact ? 12 : 14} strokeWidth={2} aria-hidden="true" />
      <span>{label}</span>
    </span>
  )
}
