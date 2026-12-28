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

export function severityRank(severity: string): number {
  return ({ CRITICAL: 3, WARNING: 2, INFO: 1 } as Record<string, number>)[severity] ?? 0
}

export function cx(...values: Array<string | false | null | undefined>): string {
  return values.filter(Boolean).join(' ')
}
