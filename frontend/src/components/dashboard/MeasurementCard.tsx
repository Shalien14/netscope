import { formatTime } from '../../lib/utils/format'

export interface MeasurementRow {
  label: string
  value: string
}

export function MeasurementCard({
  title,
  target,
  rows,
  measuredAt,
  available,
}: {
  title: string
  target?: string
  rows: MeasurementRow[]
  measuredAt?: string
  available: boolean
}) {
  if (!available || rows.length === 0) {
    return (
      <article className="measurement-card measurement-card-empty">
        <h3>{title}</h3>
        <p>No measurement reported</p>
      </article>
    )
  }
  return (
    <article className="measurement-card">
      <div className="measurement-card-heading">
        <h3>{title}</h3>
        {target && <span className="measurement-target">{target}</span>}
      </div>
      <dl className="measurement-rows">
        {rows.map((row) => (
          <div key={row.label}>
            <dt>{row.label}</dt>
            <dd>{row.value}</dd>
          </div>
        ))}
      </dl>
      {measuredAt && (
        <p className="measurement-time">
          Measured <time dateTime={measuredAt}>{formatTime(measuredAt)}</time>
        </p>
      )}
    </article>
  )
}
