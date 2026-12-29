import { describe, expect, it } from 'vitest'
import {
  DEVICE_MONITORING_INTERVAL_MS,
  HEALTH_STALE_AFTER_MS,
  cx,
  formatAge,
  formatDuration,
  formatMetric,
  formatTime,
  isStaleTimestamp,
  nextFreshnessChangeDelay,
  parseTimestamp,
  severityRank,
} from './format'

describe('format utilities', () => {
  const base = Date.parse('2026-12-01T10:00:00Z')

  it('formats snapshot ages from timestamps', () => {
    expect(formatAge('2026-12-01T10:00:00Z', base + 4_000)).toBe('just now')
    expect(formatAge('2026-12-01T09:59:45Z', base)).toBe('15s old')
    expect(formatAge('2026-12-01T09:55:00Z', base)).toBe('5m old')
    expect(formatAge('2026-12-01T08:00:00Z', base)).toBe('2h old')
    expect(formatAge('2026-11-28T10:00:00Z', base)).toBe('3d old')
    expect(formatAge('2026-12-01T10:05:00Z', base)).toBe('just now')
  })

  it('returns Unavailable for missing or invalid timestamps', () => {
    expect(formatAge(undefined, base)).toBe('Unavailable')
    expect(formatAge('not-a-date', base)).toBe('Unavailable')
    expect(formatTime(undefined)).toBe('Unavailable')
    expect(formatTime('not-a-date')).toBe('Unavailable')
  })

  it('detects stale health snapshots using the shared threshold', () => {
    const timestamp = '2026-12-01T10:00:00Z'
    expect(HEALTH_STALE_AFTER_MS).toBe(5 * 60_000)
    expect(isStaleTimestamp(timestamp, base + 4 * 60_000)).toBe(false)
    expect(isStaleTimestamp(timestamp, base + 5 * 60_000)).toBe(false)
    expect(isStaleTimestamp(timestamp, base + 5 * 60_000 + 1)).toBe(true)
    expect(isStaleTimestamp(undefined, base)).toBe(false)
    expect(isStaleTimestamp('not-a-date', base)).toBe(false)
  })

  it('parses timestamps and keeps health and device monitoring freshness separate', () => {
    expect(parseTimestamp('2026-12-01T10:00:00Z')).toBe(base)
    expect(parseTimestamp(undefined)).toBeUndefined()
    expect(parseTimestamp('not-a-date')).toBeUndefined()
    expect(HEALTH_STALE_AFTER_MS).toBe(300_000)
    expect(DEVICE_MONITORING_INTERVAL_MS).toBe(30_000)
    expect(DEVICE_MONITORING_INTERVAL_MS).not.toBe(HEALTH_STALE_AFTER_MS)
  })

  it('formats freshness thresholds as readable durations', () => {
    expect(formatDuration(30_000)).toBe('30 seconds')
    expect(formatDuration(60_000)).toBe('1 minute')
    expect(formatDuration(90_000)).toBe('1.5 minutes')
    expect(formatDuration(300_000)).toBe('5 minutes')
    expect(formatDuration(600_000)).toBe('10 minutes')
    expect(formatDuration(0)).toBe('1 second')
    expect(formatDuration(-1)).toBe('unknown duration')
    expect(formatDuration(Number.NaN)).toBe('unknown duration')
  })

  it('schedules the next age or staleness update only at output boundaries', () => {
    const timestamp = '2026-12-01T10:00:00Z'
    expect(nextFreshnessChangeDelay(undefined, base)).toBeUndefined()
    expect(nextFreshnessChangeDelay('not-a-date', base)).toBeUndefined()
    // Future timestamp: "just now" changes to "10s old" 10s after the timestamp.
    expect(nextFreshnessChangeDelay(timestamp, base - 5_000)).toBe(15_000)
    // Calm period under 10s: one timer at the 10s boundary.
    expect(nextFreshnessChangeDelay(timestamp, base)).toBe(10_000)
    expect(nextFreshnessChangeDelay(timestamp, base + 9_500)).toBe(500)
    // Per-second labels between 10s and 60s.
    expect(nextFreshnessChangeDelay(timestamp, base + 10_000)).toBe(1_000)
    expect(nextFreshnessChangeDelay(timestamp, base + 59_000)).toBe(1_000)
    // Per-minute labels after 60s.
    expect(nextFreshnessChangeDelay(timestamp, base + 60_000)).toBe(60_000)
    expect(nextFreshnessChangeDelay(timestamp, base + 120_000)).toBe(60_000)
    // At exactly 5 minutes the snapshot is not stale yet; the stale boundary fires next.
    expect(nextFreshnessChangeDelay(timestamp, base + 5 * 60_000)).toBe(250)
    // 250ms later the stale flag has flipped and the next label change is the 6 minute mark.
    expect(nextFreshnessChangeDelay(timestamp, base + 5 * 60_000 + 250)).toBe(60_000 - 250)
    // Custom thresholds are respected.
    expect(nextFreshnessChangeDelay(timestamp, base, 1_000)).toBe(1_001)
    // Long-lived snapshots re-check at most once per minute.
    expect(nextFreshnessChangeDelay(timestamp, base + 10 * 60_000)).toBe(60_000)
  })

  it('formats metrics, severity ranks, and class names safely', () => {
    expect(formatMetric(27.5, ' ms')).toBe('27.5 ms')
    expect(formatMetric(20, '%')).toBe('20.0%')
    expect(formatMetric(12.345, ' ms', 2)).toBe('12.35 ms')
    expect(formatMetric(undefined, ' ms')).toBe('Unavailable')
    expect(severityRank('CRITICAL')).toBe(3)
    expect(severityRank('warning')).toBe(2)
    expect(severityRank('INFO')).toBe(1)
    expect(severityRank('UNKNOWN')).toBe(0)
    expect(cx('a', false, null, undefined, 'b')).toBe('a b')
  })
})
