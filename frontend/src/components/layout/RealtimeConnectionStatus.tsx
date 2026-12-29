import { CircleAlert, CircleCheck, LoaderCircle, RefreshCw } from 'lucide-react'
import {
  useNetScopeEvents,
  type NetScopeEventConnectionState,
} from '../../lib/events/NetScopeEventsProvider'
import { cx } from '../../lib/utils/format'

const labels: Record<NetScopeEventConnectionState, string> = {
  connecting: 'Connecting',
  connected: 'Connected',
  reconnecting: 'Reconnecting',
  disconnected: 'Disconnected',
}

const icons: Record<NetScopeEventConnectionState, typeof CircleCheck> = {
  connecting: LoaderCircle,
  connected: CircleCheck,
  reconnecting: RefreshCw,
  disconnected: CircleAlert,
}

/**
 * Compact live-stream status, deliberately separate from the REST API connectivity chip.
 * It reports only the SSE transport state; it does not imply health assessments are live.
 */
export function RealtimeConnectionStatus() {
  const { connectionState } = useNetScopeEvents()
  const label = labels[connectionState]
  const Icon = icons[connectionState]
  const spinning = connectionState === 'connecting' || connectionState === 'reconnecting'

  return (
    <div
      className={cx('connection-status realtime-status', `is-${connectionState}`)}
      role="status"
      aria-live="polite"
      title={`Live updates: ${label}`}
      data-realtime-state={connectionState}
    >
      <Icon size={15} className={spinning ? 'spin' : ''} aria-hidden="true" />
      <span className="sr-only">Live updates: </span>
      <span className="realtime-label">{label}</span>
      <span className="connection-pulse" aria-hidden="true" />
    </div>
  )
}
