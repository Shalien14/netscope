import type { ReactNode } from 'react'
import { AlertCircle, FilterX, LoaderCircle, RefreshCw } from 'lucide-react'

export function LoadingState({ label = 'Loading network data' }: { label?: string }) {
  return (
    <div className="query-state query-loading" role="status" aria-live="polite">
      <LoaderCircle size={18} className="spin" aria-hidden="true" />
      <span>{label}</span>
    </div>
  )
}

export function ErrorState({
  title = 'Data is unavailable',
  detail = 'NetScope could not retrieve this information.',
  onRetry,
}: {
  title?: string
  detail?: string
  onRetry?: () => void
}) {
  return (
    <div className="query-state query-error" role="alert">
      <AlertCircle size={18} aria-hidden="true" />
      <div>
        <strong>{title}</strong>
        <p>{detail}</p>
        {onRetry && (
          <button type="button" className="text-button" onClick={onRetry} aria-label={`Try again: ${title}`}>
            <RefreshCw size={13} aria-hidden="true" /> Try again
          </button>
        )}
      </div>
    </div>
  )
}

export function EmptyState({
  title,
  detail,
  action,
}: {
  title: string
  detail: string
  action?: ReactNode
}) {
  return (
    <div className="empty-state">
      <span className="empty-mark" aria-hidden="true">—</span>
      <strong>{title}</strong>
      <p>{detail}</p>
      {action && <div className="empty-state-action">{action}</div>}
    </div>
  )
}

export function EmptyFilterState({
  title = 'No matching results',
  detail = 'No records match the current search or filters.',
  onClear,
  clearLabel = 'Clear filters',
}: {
  title?: string
  detail?: string
  onClear: () => void
  clearLabel?: string
}) {
  return (
    <div className="empty-filter-state">
      <FilterX size={20} aria-hidden="true" />
      <EmptyState
        title={title}
        detail={detail}
        action={<button type="button" className="secondary-button" onClick={onClear}>{clearLabel}</button>}
      />
    </div>
  )
}
