export function formatTime(value?: string, options: Intl.DateTimeFormatOptions = {
  dateStyle: 'medium',
  timeStyle: 'short',
}): string {
  if (!value) return 'Unavailable'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return 'Unavailable'
  return new Intl.DateTimeFormat(undefined, options).format(date)
}

export function formatMetric(value: number | undefined, suffix: string, digits = 1): string {
  return typeof value === 'number' && Number.isFinite(value)
    ? `${value.toFixed(digits)}${suffix}`
    : 'Unavailable'
}

export const HEALTH_STALE_AFTER_MS = 5 * 60_000

export function formatAge(value?: string, now: number = Date.now()): string {
  if (!value) return 'Unavailable'
  const timestamp = new Date(value).getTime()
  if (Number.isNaN(timestamp)) return 'Unavailable'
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
  if (!value) return false
  const timestamp = new Date(value).getTime()
  return !Number.isNaN(timestamp) && now - timestamp > maxAgeMs
}

export function severityRank(severity: string): number {
  return ({ CRITICAL: 3, WARNING: 2, INFO: 1 } as Record<string, number>)[severity?.toUpperCase()] ?? 0
}

export function cx(...values: Array<string | false | null | undefined>): string {
  return values.filter(Boolean).join(' ')
}
