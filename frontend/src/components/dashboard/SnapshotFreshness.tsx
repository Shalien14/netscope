import { Clock3 } from 'lucide-react'
import { useSnapshotFreshness, type SnapshotFreshnessOptions } from '../../lib/hooks/useSnapshotFreshness'
import {
  DEVICE_MONITORING_INTERVAL_MS,
  HEALTH_STALE_AFTER_MS,
  cx,
  formatDuration,
  formatTime,
} from '../../lib/utils/format'

/**
 * Isolated leaf component: only this row re-renders when the displayed age or
 * stale flag changes, not the whole Network Health page.
 */
export function SnapshotFreshness({
  timestamp,
  assessedAt,
  staleAfterMs,
  clock,
}: {
  timestamp?: string
  assessedAt?: string
  staleAfterMs?: number
  clock?: () => number
} & SnapshotFreshnessOptions) {
  const { age, stale } = useSnapshotFreshness(timestamp, { clock, staleAfterMs })
  const threshold = formatDuration(staleAfterMs ?? HEALTH_STALE_AFTER_MS)
  const monitoringSeconds = Math.round(DEVICE_MONITORING_INTERVAL_MS / 1000)

  return (
    <>
      <div className={cx('snapshot-age-row', stale && 'is-stale')}>
        <span>
          <Clock3 size={13} aria-hidden="true" />
          Snapshot age: <strong>{age}</strong>
          {stale && <span className="stale-flag">Stale</span>}
        </span>
        <span>
          Recorded <time dateTime={timestamp}>{formatTime(timestamp)}</time>
          {assessedAt ? ` · Assessed ${formatTime(assessedAt)}` : ''}
        </span>
      </div>
      <div role="status" aria-live="polite">
        {stale && (
          <p className="staleness-note">
            This health snapshot is more than {threshold} old (stale threshold: {threshold}). NetScope checks health
            continuously (default every 10 seconds), so this may mean recent checks or persistence are failing or
            the service is paused. Device presence is monitored separately about every {monitoringSeconds} seconds;
            this warning applies only to the health snapshot.
          </p>
        )}
      </div>
    </>
  )
}
