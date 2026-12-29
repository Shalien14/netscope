import { CircleHelp, CircleX, CircleCheck, Info, TriangleAlert } from 'lucide-react'
import { cx } from '../../lib/utils/format'

type Tone = 'healthy' | 'warning' | 'critical' | 'info' | 'unknown'

function statusTone(status: string): Tone {
  switch (status.toUpperCase()) {
    case 'HEALTHY':
    case 'ONLINE':
    case 'GOOD': return 'healthy'
    case 'DEGRADED':
    case 'ELEVATED':
    case 'SUSPECTED_OFFLINE':
    case 'WARNING': return 'warning'
    case 'UNAVAILABLE':
    case 'OFFLINE':
    case 'CRITICAL': return 'critical'
    case 'INFO': return 'info'
    default: return 'unknown'
  }
}

const symbols = {
  healthy: CircleCheck,
  warning: TriangleAlert,
  critical: CircleX,
  info: Info,
  unknown: CircleHelp,
}

export function StatusLabel({ value, compact = false }: { value?: string; compact?: boolean }) {
  const label = value || 'UNKNOWN'
  const tone = statusTone(label)
  const Icon = symbols[tone]
  return (
    <span className={cx('status-label', `tone-${tone}`, compact && 'status-compact')}>
      <Icon size={compact ? 13 : 15} strokeWidth={2} aria-hidden="true" />
      <span>{label.replaceAll('_', ' ')}</span>
    </span>
  )
}
