import { Fragment, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  ArrowDown,
  ArrowUp,
  ArrowUpDown,
  CircleHelp,
  Cpu,
  Signal,
  WifiOff,
} from 'lucide-react'
import { MetricCard } from '../../components/dashboard/MetricCard'
import { DetailPanel } from '../../components/ui/DetailPanel'
import { FilterSelect, type FilterOption } from '../../components/ui/FilterSelect'
import { EmptyFilterState, EmptyState, ErrorState, LoadingState } from '../../components/ui/QueryState'
import { SearchInput } from '../../components/ui/SearchInput'
import { StatusLabel } from '../../components/ui/StatusLabel'
import { devicesQuery } from '../../lib/api/queries'
import { formatTime } from '../../lib/utils/format'
import type { DeviceResponse } from '../../types/api'

const KNOWN_STATUSES = ['ONLINE', 'SUSPECTED_OFFLINE', 'OFFLINE', 'UNKNOWN'] as const
const NO_VALUE = 'Not reported'

type SortKey = 'hostname' | 'ip' | 'status' | 'lastObserved'
type SortDirection = 'asc' | 'desc'

function normalizedStatus(device: DeviceResponse): string {
  return (device.monitoringStatus || 'UNKNOWN').toUpperCase()
}

function humanize(value: string): string {
  return value.replaceAll('_', ' ')
}

function statusOrder(status: string): number {
  const index = (KNOWN_STATUSES as readonly string[]).indexOf(status)
  return index === -1 ? KNOWN_STATUSES.length : index
}

function parseTime(value?: string): number {
  if (!value) return 0
  const parsed = new Date(value).getTime()
  return Number.isNaN(parsed) ? 0 : parsed
}

function matchesSearch(device: DeviceResponse, query: string): boolean {
  if (!query) return true
  const haystack = [
    device.hostname ?? '',
    device.id,
    device.macAddress ?? '',
    ...(device.ipAddresses ?? []),
  ].join(' ').toLowerCase()
  return haystack.includes(query)
}

function compareDevices(a: DeviceResponse, b: DeviceResponse, key: SortKey): number {
  switch (key) {
    case 'hostname':
      return (a.hostname ?? '').localeCompare(b.hostname ?? '', undefined, { sensitivity: 'base' })
        || a.id.localeCompare(b.id)
    case 'ip':
      return (a.ipAddresses?.[0] ?? '').localeCompare(b.ipAddresses?.[0] ?? '')
        || a.id.localeCompare(b.id)
    case 'status': {
      const difference = statusOrder(normalizedStatus(a)) - statusOrder(normalizedStatus(b))
      return difference || (a.hostname ?? '').localeCompare(b.hostname ?? '', undefined, { sensitivity: 'base' })
    }
    case 'lastObserved':
      return parseTime(a.lastObserved) - parseTime(b.lastObserved) || a.id.localeCompare(b.id)
  }
}

export function DevicesPage() {
  const devices = useQuery(devicesQuery())
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [sourceFilter, setSourceFilter] = useState('ALL')
  const [sortKey, setSortKey] = useState<SortKey>('hostname')
  const [sortDirection, setSortDirection] = useState<SortDirection>('asc')
  const [expandedId, setExpandedId] = useState<string | null>(null)

  const deviceList = devices.data ?? []

  const counts = useMemo(() => {
    let online = 0
    let suspectedOffline = 0
    let offline = 0
    for (const device of deviceList) {
      const status = normalizedStatus(device)
      if (status === 'ONLINE') online += 1
      else if (status === 'SUSPECTED_OFFLINE') suspectedOffline += 1
      else if (status === 'OFFLINE') offline += 1
    }
    return {
      total: deviceList.length,
      online,
      suspectedOffline,
      offline,
      unknown: deviceList.length - online - suspectedOffline - offline,
    }
  }, [deviceList])

  const statusOptions = useMemo<FilterOption[]>(() => {
    const present = new Set(deviceList.map(normalizedStatus))
    const extras = [...present].filter((status) => !(KNOWN_STATUSES as readonly string[]).includes(status)).sort()
    return [
      { value: 'ALL', label: 'All statuses' },
      ...[...KNOWN_STATUSES, ...extras].map((status) => ({ value: status, label: humanize(status) })),
    ]
  }, [deviceList])

  const sourceOptions = useMemo<FilterOption[]>(() => {
    const sources = new Set<string>()
    for (const device of deviceList) {
      for (const source of device.discoverySources ?? []) sources.add(source)
    }
    return [
      { value: 'ALL', label: 'All sources' },
      ...[...sources].sort().map((source) => ({ value: source, label: source })),
    ]
  }, [deviceList])

  const visibleDevices = useMemo(() => {
    const query = search.trim().toLowerCase()
    const filtered = deviceList.filter((device) => {
      if (!matchesSearch(device, query)) return false
      if (statusFilter !== 'ALL' && normalizedStatus(device) !== statusFilter) return false
      if (sourceFilter !== 'ALL' && !(device.discoverySources ?? []).includes(sourceFilter)) return false
      return true
    })
    const direction = sortDirection === 'asc' ? 1 : -1
    return filtered.slice().sort((a, b) => compareDevices(a, b, sortKey) * direction)
  }, [deviceList, search, sortDirection, sortKey, sourceFilter, statusFilter])

  const hasActiveFilters = search.trim() !== '' || statusFilter !== 'ALL' || sourceFilter !== 'ALL'

  function clearFilters() {
    setSearch('')
    setStatusFilter('ALL')
    setSourceFilter('ALL')
  }

  function toggleSort(key: SortKey) {
    if (key === sortKey) {
      setSortDirection((current) => (current === 'asc' ? 'desc' : 'asc'))
      return
    }
    setSortKey(key)
    setSortDirection(key === 'lastObserved' ? 'desc' : 'asc')
  }

  function sortIcon(key: SortKey) {
    if (key !== sortKey) return <ArrowUpDown size={12} aria-hidden="true" />
    return sortDirection === 'asc'
      ? <ArrowUp size={12} aria-hidden="true" />
      : <ArrowDown size={12} aria-hidden="true" />
  }

  function sortAttribute(key: SortKey): 'ascending' | 'descending' | 'none' {
    if (key !== sortKey) return 'none'
    return sortDirection === 'asc' ? 'ascending' : 'descending'
  }

  if (devices.isError) {
    return (
      <div className="page-stack">
        <div className="panel">
          <ErrorState
            title="Device data unavailable"
            detail="NetScope could not retrieve the device inventory. Confirm the API is running and try again."
            onRetry={() => void devices.refetch()}
          />
        </div>
      </div>
    )
  }

  return (
    <div className="page-stack">
      <section className="summary-grid" aria-label="Device status summary">
        <MetricCard
          label="Discovered devices"
          value={devices.isPending ? '' : String(counts.total)}
          helper="In the local registry"
          icon={Cpu}
          tone="blue"
          loading={devices.isPending}
        />
        <MetricCard
          label="Online"
          value={devices.isPending ? '' : String(counts.online)}
          helper="Reported ONLINE"
          icon={Signal}
          tone="green"
          loading={devices.isPending}
        />
        <MetricCard
          label="Suspected offline"
          value={devices.isPending ? '' : String(counts.suspectedOffline)}
          helper="Reported SUSPECTED OFFLINE"
          icon={WifiOff}
          tone="amber"
          loading={devices.isPending}
        />
        <MetricCard
          label="Offline"
          value={devices.isPending ? '' : String(counts.offline)}
          helper="Reported OFFLINE"
          icon={WifiOff}
          tone="red"
          loading={devices.isPending}
        />
        <MetricCard
          label="Unknown"
          value={devices.isPending ? '' : String(counts.unknown)}
          helper="UNKNOWN or unrecognised status"
          icon={CircleHelp}
          tone="blue"
          loading={devices.isPending}
        />
      </section>

      <div className="panel">
        <div className="panel-heading">
          <div>
            <p className="eyebrow">REGISTERED DEVICES</p>
            <h2>Device inventory</h2>
          </div>
          {!devices.isPending && (
            <span className="panel-count">
              Showing {visibleDevices.length} of {deviceList.length}
            </span>
          )}
        </div>

        {devices.isPending ? (
          <LoadingState label="Loading device inventory" />
        ) : deviceList.length === 0 ? (
          <EmptyState
            title="No devices discovered"
            detail="NetScope has not registered any devices yet. Discovery runs during startup and stores known devices in the local registry."
          />
        ) : (
          <>
            <div className="inventory-controls" role="search" aria-label="Filter devices">
              <SearchInput
                label="Search devices"
                value={search}
                onChange={setSearch}
                placeholder="Hostname, IP, MAC, or UUID"
              />
              <FilterSelect
                label="Monitoring status"
                value={statusFilter}
                options={statusOptions}
                onChange={setStatusFilter}
              />
              <FilterSelect
                label="Discovery source"
                value={sourceFilter}
                options={sourceOptions}
                onChange={setSourceFilter}
              />
              {hasActiveFilters && (
                <button type="button" className="secondary-button clear-filter-button" onClick={clearFilters}>
                  Clear filters
                </button>
              )}
            </div>

            {visibleDevices.length === 0 ? (
              <EmptyFilterState
                title="No matching devices"
                detail="No devices match the current search, status, and discovery source filters."
                onClear={clearFilters}
              />
            ) : (
              <div className="table-scroll">
                <table className="inventory-table">
                  <caption className="sr-only">Discovered NetScope devices and monitoring status</caption>
                  <thead>
                    <tr>
                      <th scope="col" aria-sort={sortAttribute('hostname')}>
                        <button type="button" className="sort-button" onClick={() => toggleSort('hostname')}>
                          Hostname {sortIcon('hostname')}
                        </button>
                      </th>
                      <th scope="col" aria-sort={sortAttribute('ip')}>
                        <button type="button" className="sort-button" onClick={() => toggleSort('ip')}>
                          IP addresses {sortIcon('ip')}
                        </button>
                      </th>
                      <th scope="col">MAC address</th>
                      <th scope="col">Interface</th>
                      <th scope="col">Sources</th>
                      <th scope="col" aria-sort={sortAttribute('status')}>
                        <button type="button" className="sort-button" onClick={() => toggleSort('status')}>
                          Status {sortIcon('status')}
                        </button>
                      </th>
                      <th scope="col" aria-sort={sortAttribute('lastObserved')}>
                        <button type="button" className="sort-button" onClick={() => toggleSort('lastObserved')}>
                          Last observed {sortIcon('lastObserved')}
                        </button>
                      </th>
                      <th scope="col"><span className="sr-only">Device information</span></th>
                    </tr>
                  </thead>
                  <tbody>
                    {visibleDevices.map((device) => {
                      const isExpanded = expandedId === device.id
                      const detailId = `device-detail-${device.id}`
                      const hostname = device.hostname || 'Unnamed device'
                      const status = normalizedStatus(device)
                      const sources = device.discoverySources ?? []
                      return (
                        <Fragment key={device.id}>
                          <tr className="inventory-row">
                            <td data-label="Hostname">
                              <strong className="device-hostname">{hostname}</strong>
                              <span className="device-uuid">{device.id}</span>
                            </td>
                            <td data-label="IP addresses">
                              {device.ipAddresses?.length ? device.ipAddresses.join(', ') : NO_VALUE}
                            </td>
                            <td data-label="MAC address">{device.macAddress || NO_VALUE}</td>
                            <td data-label="Interface">{device.interfaceName || NO_VALUE}</td>
                            <td data-label="Sources">
                              {sources.length ? (
                                <span className="tag-list">
                                  {sources.map((source) => <span key={source} className="data-tag">{source}</span>)}
                                </span>
                              ) : NO_VALUE}
                            </td>
                            <td data-label="Status"><StatusLabel value={status} compact /></td>
                            <td data-label="Last observed">
                              {device.lastObserved ? (
                                <time dateTime={device.lastObserved}>{formatTime(device.lastObserved)}</time>
                              ) : NO_VALUE}
                            </td>
                            <td className="inventory-actions-cell">
                              <button
                                type="button"
                                className="secondary-button compact-button"
                                aria-expanded={isExpanded}
                                aria-controls={detailId}
                                onClick={() => setExpandedId(isExpanded ? null : device.id)}
                              >
                                {isExpanded ? 'Hide' : 'Details'}
                              </button>
                            </td>
                          </tr>
                          {isExpanded && (
                            <tr className="inventory-detail-row" id={detailId}>
                              <td colSpan={8}>
                                <DetailPanel
                                  title={hostname}
                                  eyebrow="DEVICE INFORMATION"
                                  onClose={() => setExpandedId(null)}
                                >
                                  <dl className="info-grid">
                                    <div><dt>Hostname</dt><dd>{device.hostname || NO_VALUE}</dd></div>
                                    <div><dt>Device UUID</dt><dd className="mono-value">{device.id}</dd></div>
                                    <div><dt>IP addresses</dt><dd>{device.ipAddresses?.length ? device.ipAddresses.join(', ') : NO_VALUE}</dd></div>
                                    <div><dt>MAC address</dt><dd>{device.macAddress || NO_VALUE}</dd></div>
                                    <div><dt>Interface</dt><dd>{device.interfaceName || NO_VALUE}</dd></div>
                                    <div>
                                      <dt>Discovery sources</dt>
                                      <dd>{sources.length ? sources.join(', ') : NO_VALUE}</dd>
                                    </div>
                                    <div>
                                      <dt>First seen</dt>
                                      <dd>{device.firstSeen ? <time dateTime={device.firstSeen}>{formatTime(device.firstSeen)}</time> : NO_VALUE}</dd>
                                    </div>
                                    <div>
                                      <dt>Last observed</dt>
                                      <dd>{device.lastObserved ? <time dateTime={device.lastObserved}>{formatTime(device.lastObserved)}</time> : NO_VALUE}</dd>
                                    </div>
                                    <div><dt>Monitoring status</dt><dd><StatusLabel value={status} /></dd></div>
                                    <div>
                                      <dt>Last monitoring evaluation</dt>
                                      <dd>
                                        {device.lastMonitoringEvaluationTime ? (
                                          <time dateTime={device.lastMonitoringEvaluationTime}>
                                            {formatTime(device.lastMonitoringEvaluationTime)}
                                          </time>
                                        ) : NO_VALUE}
                                      </dd>
                                    </div>
                                  </dl>
                                </DetailPanel>
                              </td>
                            </tr>
                          )}
                        </Fragment>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  )
}
