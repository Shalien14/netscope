import {
  DEFAULT_HISTORY_LIMIT,
  normalizeHistoryLimit,
} from '../../lib/api/queries'

/** Limit values offered in the History selector. Any other valid URL limit is added dynamically. */
export const HISTORY_LIMIT_OPTIONS = [10, 20, 50, 100] as const

export type HistoryTab = 'all' | 'health' | 'diagnostics'
export const HISTORY_TABS: HistoryTab[] = ['all', 'health', 'diagnostics']

/**
 * Parses the `limit` query parameter. Missing or non-numeric values fall back
 * to the default (20); numeric values are clamped to the API-supported 1-100 range.
 */
export function parseHistoryLimit(raw: string | null | undefined): number {
  if (raw == null) return DEFAULT_HISTORY_LIMIT
  const trimmed = raw.trim()
  if (!/^-?\d+$/.test(trimmed)) return DEFAULT_HISTORY_LIMIT
  return normalizeHistoryLimit(Number(trimmed))
}

/** Parses the `tab` query parameter; unknown values fall back to "all". */
export function parseHistoryTab(raw: string | null | undefined): HistoryTab {
  return raw === 'health' || raw === 'diagnostics' ? raw : 'all'
}

/** Preset limit options plus the active limit when a URL supplied a non-preset value. */
export function historyLimitOptions(activeLimit: number): number[] {
  return [...new Set<number>([...HISTORY_LIMIT_OPTIONS, normalizeHistoryLimit(activeLimit)])]
    .sort((a, b) => a - b)
}
