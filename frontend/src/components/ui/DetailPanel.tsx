import type { ReactNode } from 'react'
import { X } from 'lucide-react'

export function DetailPanel({
  title,
  eyebrow,
  onClose,
  actions,
  children,
}: {
  title: string
  eyebrow?: string
  onClose?: () => void
  actions?: ReactNode
  children: ReactNode
}) {
  return (
    <section className="detail-panel" aria-label={`${title} details`}>
      <div className="detail-panel-heading">
        <div>
          {eyebrow && <p className="eyebrow">{eyebrow}</p>}
          <h3>{title}</h3>
        </div>
        <div className="detail-panel-actions">
          {actions}
          {onClose && (
            <button
              type="button"
              className="icon-button"
              onClick={onClose}
              aria-label={`Close ${title} details`}
            >
              <X size={15} aria-hidden="true" />
            </button>
          )}
        </div>
      </div>
      {children}
    </section>
  )
}
