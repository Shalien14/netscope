import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { DevicesPage } from './DevicesPage'
import { queryKeys } from '../../lib/api/queries'
import { createTestQueryClient, makeDevice } from '../../test/fixtures'
import type { DeviceResponse } from '../../types/api'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const devices: DeviceResponse[] = [
  makeDevice({ id: '11111111-1111-4111-8111-111111111111', hostname: 'laptop', ipAddresses: ['192.168.1.11'], macAddress: 'AA:BB:CC:DD:EE:01', monitoringStatus: 'ONLINE', lastObserved: '2026-12-01T10:20:00Z', discoverySources: ['ARP_CACHE'] }),
  makeDevice({ id: '22222222-2222-4222-8222-222222222222', hostname: 'phone', ipAddresses: ['192.168.1.12'], macAddress: 'AA:BB:CC:DD:EE:02', monitoringStatus: 'SUSPECTED_OFFLINE', lastObserved: '2026-12-01T10:18:00Z', discoverySources: ['ACTIVE_PROBE'], lastMonitoringEvaluationTime: undefined }),
  makeDevice({ id: '33333333-3333-4333-8333-333333333333', hostname: 'printer', ipAddresses: ['192.168.1.13'], macAddress: 'AA:BB:CC:DD:EE:03', monitoringStatus: 'OFFLINE', lastObserved: '2026-12-01T10:10:00Z', discoverySources: ['ACTIVE_PROBE', 'ARP_CACHE'] }),
  makeDevice({ id: '44444444-4444-4444-8444-444444444444', hostname: 'camera', ipAddresses: ['192.168.1.14'], macAddress: 'AA:BB:CC:DD:EE:04', monitoringStatus: 'UNKNOWN', lastObserved: '2026-12-01T10:22:00Z', discoverySources: ['ARP_CACHE'] }),
  makeDevice({ id: '55555555-5555-4555-8555-555555555555', hostname: 'sensor', ipAddresses: ['192.168.1.15'], macAddress: 'AA:BB:CC:DD:EE:05', monitoringStatus: 'PROBING', lastObserved: '2026-12-01T10:25:00Z', discoverySources: ['MANUAL'] }),
]

function renderDevices(deviceList: DeviceResponse[] = devices) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.devices, deviceList)
  return render(
    <QueryClientProvider client={client}>
      <DevicesPage />
    </QueryClientProvider>,
  )
}

function metricCard(label: string): HTMLElement {
  const labelElement = screen.getByText(label, { selector: '.metric-label' })
  const card = labelElement.closest('article')
  if (!card) throw new Error(`Metric card not found for ${label}`)
  return card
}

function rowHostnames(): string[] {
  return [...document.querySelectorAll('tbody tr.inventory-row .device-hostname')].map((node) => node.textContent ?? '')
}

describe('DevicesPage', () => {
  it('renders the device inventory from API data', () => {
    renderDevices()

    expect(screen.getByText('laptop')).toBeInTheDocument()
    expect(screen.getByText('AA:BB:CC:DD:EE:01')).toBeInTheDocument()
    const table = screen.getByRole('table')
    expect(within(table).getAllByText('ARP_CACHE')).toHaveLength(3)
    expect(within(table).getAllByText('ACTIVE_PROBE')).toHaveLength(2)
    expect(within(table).getByText('11111111-1111-4111-8111-111111111111')).toBeInTheDocument()
    expect(within(table).getAllByText('192.168.1.11').length).toBeGreaterThanOrEqual(1)
    expect(document.querySelector('time[datetime="2026-12-01T10:20:00Z"]')).not.toBeNull()
    expect(within(table).getByText('ONLINE')).toBeInTheDocument()
    expect(within(table).getByText('SUSPECTED OFFLINE')).toBeInTheDocument()
    expect(within(table).getByText('OFFLINE')).toBeInTheDocument()
  })

  it('counts only statuses reported by the backend, including unknown and unrecognised values', () => {
    renderDevices()

    expect(within(metricCard('Discovered devices')).getByText('5')).toBeInTheDocument()
    expect(within(metricCard('Online')).getByText('1')).toBeInTheDocument()
    expect(within(metricCard('Suspected offline')).getByText('1')).toBeInTheDocument()
    expect(within(metricCard('Offline')).getByText('1')).toBeInTheDocument()
    expect(within(metricCard('Unknown')).getByText('2')).toBeInTheDocument()
    const table = screen.getByRole('table')
    expect(within(table).getAllByText('UNKNOWN').length).toBeGreaterThanOrEqual(1)
    expect(within(table).getByText('PROBING')).toBeInTheDocument()
  })

  it('searches by hostname, IP address, MAC address, and UUID', async () => {
    const user = userEvent.setup()
    renderDevices()
    const search = screen.getByLabelText('Search devices')

    await user.type(search, 'phone')
    expect(rowHostnames()).toEqual(['phone'])

    await user.clear(search)
    await user.type(search, '192.168.1.13')
    expect(rowHostnames()).toEqual(['printer'])

    await user.clear(search)
    await user.type(search, 'aa:bb:cc:dd:ee:05')
    expect(rowHostnames()).toEqual(['sensor'])

    await user.clear(search)
    await user.type(search, '44444444-4444-4444-8444-444444444444')
    expect(rowHostnames()).toEqual(['camera'])
    expect(screen.getByText('Showing 1 of 5')).toBeInTheDocument()
  })

  it('filters by monitoring status and discovery source and clears all filters', async () => {
    const user = userEvent.setup()
    renderDevices()

    await user.selectOptions(screen.getByLabelText('Monitoring status'), 'OFFLINE')
    expect(rowHostnames()).toEqual(['printer'])

    await user.selectOptions(screen.getByLabelText('Monitoring status'), 'ALL')
    await user.selectOptions(screen.getByLabelText('Discovery source'), 'ARP_CACHE')
    expect(rowHostnames()).toEqual(['camera', 'laptop', 'printer'])

    await user.type(screen.getByLabelText('Search devices'), 'no-such-device')
    expect(screen.getByText('No matching devices')).toBeInTheDocument()

    expect(screen.getAllByRole('button', { name: 'Clear filters' }).length).toBeGreaterThanOrEqual(1)
    await user.click(screen.getAllByRole('button', { name: 'Clear filters' })[1])
    expect(rowHostnames()).toEqual(['camera', 'laptop', 'phone', 'printer', 'sensor'])
    expect(screen.getByLabelText('Monitoring status')).toHaveValue('ALL')
    expect(screen.getByLabelText('Discovery source')).toHaveValue('ALL')
    expect(screen.getByLabelText('Search devices')).toHaveValue('')
  })

  it('sorts rows by hostname and last observed time', async () => {
    const user = userEvent.setup()
    renderDevices()

    expect(rowHostnames()).toEqual(['camera', 'laptop', 'phone', 'printer', 'sensor'])

    await user.click(screen.getByRole('button', { name: 'Hostname' }))
    expect(rowHostnames()).toEqual(['sensor', 'printer', 'phone', 'laptop', 'camera'])

    await user.click(screen.getByRole('button', { name: 'Last observed' }))
    expect(rowHostnames()).toEqual(['sensor', 'camera', 'laptop', 'phone', 'printer'])
  })

  it('expands an accessible information panel with complete device data and missing evaluation state', async () => {
    const user = userEvent.setup()
    renderDevices()

    const laptopRow = screen.getByText('laptop').closest('tr')
    if (!laptopRow) throw new Error('Laptop row not found')
    const detailsButton = within(laptopRow).getByRole('button', { name: 'Details' })
    await user.click(detailsButton)

    expect(detailsButton).toHaveAttribute('aria-expanded', 'true')
    const panel = screen.getByRole('region', { name: 'laptop details' })
    expect(within(panel).getByText('Device UUID')).toBeInTheDocument()
    expect(within(panel).getByText('First seen')).toBeInTheDocument()
    expect(within(panel).getByText('Last monitoring evaluation')).toBeInTheDocument()
    expect(within(panel).getByText('Discovery sources')).toBeInTheDocument()

    await user.click(within(panel).getByRole('button', { name: 'Close laptop details' }))
    expect(detailsButton).toHaveAttribute('aria-expanded', 'false')

    const phoneRow = screen.getByText('phone').closest('tr')
    if (!phoneRow) throw new Error('Phone row not found')
    await user.click(within(phoneRow).getByRole('button', { name: 'Details' }))
    const phonePanel = screen.getByRole('region', { name: 'phone details' })
    const evaluationLabel = within(phonePanel).getByText('Last monitoring evaluation')
    expect(evaluationLabel.parentElement).toHaveTextContent('Not reported')
  })

  it('shows an empty inventory state when no devices are returned', () => {
    renderDevices([])

    expect(screen.getByText('No devices discovered')).toBeInTheDocument()
    expect(within(metricCard('Discovered devices')).getByText('0')).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })

  it('shows an API error state when the devices request fails', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const client = createTestQueryClient()
    render(
      <QueryClientProvider client={client}>
        <DevicesPage />
      </QueryClientProvider>,
    )

    expect(await screen.findByText('Device data unavailable')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Try again/ })).toBeInTheDocument()
  })
})
