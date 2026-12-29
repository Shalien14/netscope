import { describe, expect, it } from 'vitest'
import {
  HEALTH_STALE_AFTER_MS,
  cx,
  formatAge,
  formatMetric,
  formatTime,
  isStaleTimestamp,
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
