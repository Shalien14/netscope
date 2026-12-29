import { useId, type ReactNode } from 'react'
import { cx } from '../../lib/utils/format'

interface PanelProps {
  title: string
  eyebrow?: string
  action?: ReactNode
  className?: string
  children: ReactNode
}

export function Panel({ title, eyebrow, action, className, children }: PanelProps) {
  const headingId = useId()
  return (
    <section className={cx('panel', className)} aria-labelledby={headingId}>
      <div className="panel-heading">
        <div>
          {eyebrow && <p className="eyebrow">{eyebrow}</p>}
          <h2 id={headingId}>{title}</h2>
        </div>
        {action}
      </div>
      {children}
    </section>
  )
}
