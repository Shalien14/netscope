import type { DiagnosticFindingResponse } from '../types/api'
import { severityRank } from './utils/format'

export interface SeverityCounts {
  total: number
  critical: number
  warning: number
  info: number
  other: number
}

export function countSeverities(findings?: DiagnosticFindingResponse[]): SeverityCounts {
  const safeFindings = findings ?? []
  const counts: SeverityCounts = { total: safeFindings.length, critical: 0, warning: 0, info: 0, other: 0 }
  for (const finding of safeFindings) {
    switch ((finding.severity || '').toUpperCase()) {
      case 'CRITICAL': counts.critical += 1; break
      case 'WARNING': counts.warning += 1; break
      case 'INFO': counts.info += 1; break
      default: counts.other += 1
    }
  }
  return counts
}

export function highestSeverity(findings?: DiagnosticFindingResponse[]): string | undefined {
  const sorted = (findings ?? []).slice().sort((a, b) => severityRank(b.severity) - severityRank(a.severity))
  return sorted[0]?.severity
}
