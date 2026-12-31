export function formatTime(value?: string, options: Intl.DateTimeFormatOptions = {
  dateStyle: 'medium',
  timeStyle: 'short',
}): string {
  if (!value) return 'Unavailable'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return 'Unavailable'
  return new Intl.DateTimeFormat(undefined, options).format(date)
}

const BYTE_UNITS = ['B', 'KB', 'MB', 'GB', 'TB', 'PB'] as const

/** Formats an exact byte count with binary units. Missing values are never shown as zero. */
export function formatBytes(value?: number, digits = 1): string {
  if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) return 'Unavailable'
  if (value < 1024) return `${Math.round(value)} B`
  let scaled = value
  let unitIndex = 0
  while (scaled >= 1024 && unitIndex < BYTE_UNITS.length - 1) {
    scaled /= 1024
    unitIndex += 1
  }
  const rounded = scaled >= 100 ? scaled.toFixed(0) : scaled.toFixed(digits)
  return `${rounded} ${BYTE_UNITS[unitIndex]}`
}

/** Formats a bytes-per-second rate. Missing values are never shown as zero. */
export function formatRate(value?: number): string {
  const bytes = formatBytes(value)
  return bytes === 'Unavailable' ? bytes : `${bytes}/s`
}

export function formatMetric(value: number | undefined, suffix: string, digits = 1): string {
  return typeof value === 'number' && Number.isFinite(value)
    ? `${value.toFixed(digits)}${suffix}`
    : 'Unavailable'
}

/**
 * Central freshness threshold for persisted health snapshots. Health checks
 * run continuously on the backend, so a snapshot older than this is flagged
 * as stale rather than presented as a live measurement.
 */
export const HEALTH_STALE_AFTER_MS = 5 * 60_000

/** Refresh cadence for device presence monitoring (backend schedule). */
export const DEVICE_MONITORING_INTERVAL_MS = 30_000

const FRESHNESS_MAX_DELAY_MS = 60_000
const FRESHNESS_MIN_DELAY_MS = 250

export function parseTimestamp(value?: string): number | undefined {
  if (!value) return undefined
  const timestamp = new Date(value).getTime()
  return Number.isNaN(timestamp) ? undefined : timestamp
}

export function formatAge(value?: string, now: number = Date.now()): string {
  const timestamp = parseTimestamp(value)
  if (timestamp === undefined) return 'Unavailable'
  const elapsedSeconds = Math.max(0, Math.floor((now - timestamp) / 1000))
  if (elapsedSeconds < 10) return 'just now'
  if (elapsedSeconds < 60) return `${elapsedSeconds}s old`
  const minutes = Math.floor(elapsedSeconds / 60)
  if (minutes < 60) return `${minutes}m old`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours}h old`
  return `${Math.floor(hours / 24)}d old`
}

export function isStaleTimestamp(
  value?: string,
  now: number = Date.now(),
  maxAgeMs: number = HEALTH_STALE_AFTER_MS,
): boolean {
  const timestamp = parseTimestamp(value)
  return timestamp !== undefined && now - timestamp > maxAgeMs
}

/** Human-readable duration used in freshness and threshold messages. */
export function formatDuration(milliseconds: number): string {
  if (!Number.isFinite(milliseconds) || milliseconds < 0) return 'unknown duration'
  if (milliseconds >= 60_000) {
    const minutes = milliseconds / 60_000
    const rounded = Number.isInteger(minutes) ? minutes : Number(minutes.toFixed(1))
    return `${rounded} ${rounded === 1 ? 'minute' : 'minutes'}`
  }
  const seconds = Math.max(1, Math.round(milliseconds / 1000))
  return `${seconds} ${seconds === 1 ? 'second' : 'seconds'}`
}

/**
 * Returns the delay until the displayed age label or the stale flag next
 * changes, so timers only fire when the visible output actually changes.
 * The delay is capped so long-lived snapshots still re-check periodically.
 */
export function nextFreshnessChangeDelay(
  value?: string,
  now: number = Date.now(),
  maxAgeMs: number = HEALTH_STALE_AFTER_MS,
): number | undefined {
  const timestamp = parseTimestamp(value)
  if (timestamp === undefined || !Number.isFinite(now) || !Number.isFinite(maxAgeMs)) return undefined
  // Deliberately not clamped: future timestamps keep "just now" until 10s after the timestamp.
  const elapsed = now - timestamp

  let nextElapsed: number
  if (elapsed < 10_000) nextElapsed = 10_000
  else if (elapsed < 60_000) nextElapsed = (Math.floor(elapsed / 1000) + 1) * 1000
  else nextElapsed = (Math.floor(elapsed / 60_000) + 1) * 60_000

  // The stale flag flips as soon as elapsed time exceeds the threshold.
  if (elapsed <= maxAgeMs && maxAgeMs + 1 < nextElapsed) nextElapsed = maxAgeMs + 1

  const delay = nextElapsed - elapsed
  return Math.min(FRESHNESS_MAX_DELAY_MS, Math.max(FRESHNESS_MIN_DELAY_MS, delay))
}

export function severityRank(severity: string): number {
  return ({ CRITICAL: 3, WARNING: 2, INFO: 1 } as Record<string, number>)[severity?.toUpperCase()] ?? 0
}

export function cx(...values: Array<string | false | null | undefined>): string {
  return values.filter(Boolean).join(' ')
}
