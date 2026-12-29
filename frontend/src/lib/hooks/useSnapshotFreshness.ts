import { useEffect, useRef, useState } from 'react'
import {
  HEALTH_STALE_AFTER_MS,
  formatAge,
  isStaleTimestamp,
  nextFreshnessChangeDelay,
} from '../utils/format'

export interface SnapshotFreshnessOptions {
  /** Injectable clock, primarily for deterministic tests. Defaults to Date.now. */
  clock?: () => number
  /** Age after which a snapshot is considered stale. Defaults to HEALTH_STALE_AFTER_MS. */
  staleAfterMs?: number
}

export interface SnapshotFreshnessState {
  now: number
  age: string
  stale: boolean
  staleAfterMs: number
}

/**
 * Tracks the displayed age and staleness of a timestamp without refetching
 * anything. A timeout is scheduled only for the next moment the age label or
 * stale flag changes, so hosts do not re-render on every second.
 */
export function useSnapshotFreshness(
  timestamp?: string,
  { clock = Date.now, staleAfterMs = HEALTH_STALE_AFTER_MS }: SnapshotFreshnessOptions = {},
): SnapshotFreshnessState {
  const clockRef = useRef(clock)
  clockRef.current = clock
  const [tick, setTick] = useState(0)

  useEffect(() => {
    const currentNow = clockRef.current()
    const delay = nextFreshnessChangeDelay(timestamp, currentNow, staleAfterMs)
    if (delay === undefined) return
    const timer = setTimeout(() => setTick((value) => value + 1), delay)
    return () => clearTimeout(timer)
  }, [staleAfterMs, tick, timestamp])

  const now = clockRef.current()
  return {
    now,
    age: formatAge(timestamp, now),
    stale: isStaleTimestamp(timestamp, now, staleAfterMs),
    staleAfterMs,
  }
}
