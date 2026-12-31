import { useState, type ReactNode } from 'react'
import { RotateCcw, Server, Trash2 } from 'lucide-react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Panel } from '../../components/ui/Panel'
import { ErrorState, LoadingState } from '../../components/ui/QueryState'
import { queryKeys, resetSystemMutation, restartSystemMutation, systemManagementStatusQuery } from '../../lib/api/queries'
import { formatTime } from '../../lib/utils/format'

type Action = 'restart' | 'reset' | undefined

export function SettingsPage() {
  const queryClient = useQueryClient()
  const status = useQuery(systemManagementStatusQuery())
  const refreshManagementStatus = () => queryClient.invalidateQueries({ queryKey: queryKeys.systemManagement })
  const restart = useMutation({
    ...restartSystemMutation(),
    onSuccess: (value) => queryClient.setQueryData(queryKeys.systemManagement, value),
    onError: refreshManagementStatus,
  })
  const reset = useMutation({
    ...resetSystemMutation(),
    onSuccess: (value) => queryClient.setQueryData(queryKeys.systemManagement, value),
    onError: refreshManagementStatus,
  })
  const [action, setAction] = useState<Action>()
  const [confirmation, setConfirmation] = useState('')
  const busy = restart.isPending || reset.isPending
  const result = restart.data ?? reset.data
  const failure = restart.error ?? reset.error

  function closeDialog() {
    if (!busy) { setAction(undefined); setConfirmation('') }
  }

  function submit() {
    if (action === 'restart') restart.mutate()
    if (action === 'reset' && confirmation === 'RESET') reset.mutate(confirmation)
  }

  if (status.isPending) return <LoadingState label="Loading system management status" />
  if (status.isError && !status.data) return <ErrorState title="System status unavailable" detail="NetScope could not retrieve backend management status." onRetry={() => void status.refetch()} />
  const current = status.data
  return <div className="settings-page">
    <Panel title="System Management" eyebrow="BACKEND LIFECYCLE AND PERSISTENT DATA">
      <p className="settings-intro">Manage the NetScope runtime. Restarting preserves stored measurements; resetting deletes all persistent NetScope data and creates a new database.</p>
      <div className="management-status-grid">
        <StatusCard label="Backend status" value={current.backendStatus} icon={<Server size={17} />} />
        <StatusCard label="Collector status" value={current.collectorStatus} icon={<RotateCcw size={17} />} />
        <div className="management-startup"><span>Last successful startup</span><strong>{current.lastSuccessfulStartupAt ? formatTime(current.lastSuccessfulStartupAt) : 'Not available'}</strong></div>
      </div>
      <p className="settings-status-detail" role="status">{busy ? 'Applying system-management operation…' : result?.detail ?? current.detail}</p>
      {failure && <p className="settings-error" role="alert">The operation could not be completed. The backend may still be recovering; check the status again.</p>}
      <div className="management-actions">
        <div className="management-action"><div><h3>Restart Backend</h3><p>Stops scheduled monitoring and traffic collection, closes resources, and starts the runtime again without deleting stored data.</p></div><button type="button" className="secondary-button" disabled={busy} onClick={() => setAction('restart')}><RotateCcw size={14} /> Restart</button></div>
        <div className="management-action management-action-danger"><div><h3>Reset All Data</h3><p>Deletes persisted devices, health history, diagnostics, traffic data, and the configured SQLite database. Application configuration and credentials are not changed.</p></div><button type="button" className="danger-button" disabled={busy} onClick={() => setAction('reset')}><Trash2 size={14} /> Reset all data</button></div>
      </div>
    </Panel>
    {action && <div className="management-dialog-backdrop" role="presentation"><div className="management-dialog" role="dialog" aria-modal="true" aria-labelledby="management-dialog-title"><h2 id="management-dialog-title">{action === 'reset' ? 'Reset all NetScope data?' : 'Restart the NetScope backend?'}</h2><p>{action === 'reset' ? 'This permanently deletes all stored NetScope data. This cannot be undone.' : 'Stored data will be preserved, but the API will briefly be unavailable while the runtime restarts.'}</p>{action === 'reset' && <label>Type RESET to confirm<input aria-label="Reset confirmation" value={confirmation} onChange={(event) => setConfirmation(event.target.value)} autoComplete="off" /></label>}<div className="management-dialog-actions"><button type="button" className="secondary-button" disabled={busy} onClick={closeDialog}>Cancel</button><button type="button" className={action === 'reset' ? 'danger-button' : 'primary-button'} disabled={busy || (action === 'reset' && confirmation !== 'RESET')} onClick={submit}>{busy ? 'Working…' : action === 'reset' ? 'Confirm reset' : 'Confirm restart'}</button></div></div></div>}
  </div>
}

function StatusCard({ label, value, icon }: { label: string; value: string; icon: ReactNode }) {
  const normalized = value.toLowerCase()
  return <div className={`management-status-card management-status-${normalized}`}><div>{icon}<span>{label}</span></div><strong>{value}</strong></div>
}
