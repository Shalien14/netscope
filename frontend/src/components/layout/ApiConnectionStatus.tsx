import { useQuery } from '@tanstack/react-query'
import { CircleAlert, CircleCheck, LoaderCircle } from 'lucide-react'
import { systemQuery } from '../../lib/api/queries'
import { cx } from '../../lib/utils/format'

export function ApiConnectionStatus() {
  const query = useQuery(systemQuery())
  const connected = !query.isError && query.data?.apiStatus?.toUpperCase() === 'UP'
  const Icon = query.isPending ? LoaderCircle : connected ? CircleCheck : CircleAlert
  const label = query.isPending ? 'Checking API' : connected ? 'API connected' : 'API unavailable'

  return (
    <div className={cx('connection-status api-status', connected && 'is-connected', !connected && !query.isPending && 'is-disconnected')} role="status" aria-live="polite">
      <Icon size={15} className={query.isPending ? 'spin' : ''} aria-hidden="true" />
      <span className="connection-label">{label}</span>
      <span className="connection-pulse" aria-hidden="true" />
    </div>
  )
}
