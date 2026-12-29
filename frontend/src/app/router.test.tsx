import { QueryClientProvider, type QueryClient } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { RouterProvider, createMemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { appRoutes } from './router'
import { queryKeys } from '../lib/api/queries'
import {
  createTestQueryClient,
  makeDevice,
  makeDiagnosticHistory,
  makeHealth,
  makeHealthHistory,
  makeReport,
  makeSystem,
} from '../test/fixtures'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

function renderApp(initialEntries: string[], seed?: (client: QueryClient) => void) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  seed?.(client)
  const router = createMemoryRouter(appRoutes, { initialEntries })
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
  return { router, client }
}

describe('application routing', () => {
  it('shows a useful 404 page with the correct heading for unknown routes', async () => {
    renderApp(['/does-not-exist'])

    expect(screen.getByRole('heading', { level: 1, name: 'Page not found' })).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: "We couldn't find that page" })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Back to overview/i })).toHaveAttribute('href', '/')
  })

  it('uses the diagnostic report title and keeps Sentinel active on detail routes', async () => {
    renderApp(['/sentinel/31'], (client) => {
      client.setQueryData(queryKeys.diagnostic(31), makeReport({ reportId: 31 }))
    })

    expect(screen.getByRole('heading', { level: 1, name: 'Diagnostic report' })).toBeInTheDocument()
    expect(await screen.findByRole('heading', { level: 2, name: 'Report #31' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sentinel' })).toHaveAttribute('aria-current', 'page')
  })

  it('updates page titles and active navigation, and supports back and forward navigation', async () => {
    const user = userEvent.setup()
    const { router } = renderApp(['/devices'], (client) => {
      client.setQueryData(queryKeys.devices, [])
      client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
      client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory())
    })

    expect(screen.getByRole('heading', { level: 1, name: 'Devices' })).toBeInTheDocument()
    expect(await screen.findByText('No devices discovered')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Devices' })).toHaveAttribute('aria-current', 'page')

    await user.click(screen.getByRole('link', { name: 'History' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'History' })).toBeInTheDocument()
    expect(await screen.findByText('No history yet')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'History' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: 'Devices' })).not.toHaveAttribute('aria-current')

    await router.navigate(-1)
    await waitFor(() => {
      expect(screen.getByRole('heading', { level: 1, name: 'Devices' })).toBeInTheDocument()
    })
    expect(await screen.findByText('No devices discovered')).toBeInTheDocument()

    await router.navigate(1)
    await waitFor(() => {
      expect(screen.getByRole('heading', { level: 1, name: 'History' })).toBeInTheDocument()
    })
    expect(await screen.findByText('No history yet')).toBeInTheDocument()
  })

  it('keeps existing overview links working', async () => {
    const user = userEvent.setup()
    renderApp(['/'], (client) => {
      client.setQueryData(queryKeys.interfaces, [
        { name: 'en0', displayName: 'Wi-Fi', ipAddress: '192.168.1.20', status: 'UP', loopback: false },
      ])
      client.setQueryData(queryKeys.gateway, { available: true, ipAddress: '192.168.1.1', interfaceName: 'en0' })
      client.setQueryData(queryKeys.subnet, {
        available: true,
        interfaceName: 'en0',
        localIpAddress: '192.168.1.20',
        networkAddress: '192.168.1.0',
        broadcastAddress: '192.168.1.255',
        prefixLength: 24,
      })
      client.setQueryData(queryKeys.devices, [makeDevice()])
      client.setQueryData(queryKeys.health, makeHealth())
      client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
      client.setQueryData(queryKeys.diagnostics, makeReport())
      client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory())
    })

    expect(screen.getByRole('heading', { level: 1, name: 'Network overview' })).toBeInTheDocument()
    await user.click(await screen.findByRole('link', { name: 'Open network health' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Network health' })).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: 'External connectivity is impaired.' })).toBeInTheDocument()
  })

  it('links Overview diagnostic activity directly to the report detail route', async () => {
    const user = userEvent.setup()
    const report = makeReport({ reportId: 31 })
    renderApp(['/'], (client) => {
      client.setQueryData(queryKeys.interfaces, [])
      client.setQueryData(queryKeys.gateway, { available: false })
      client.setQueryData(queryKeys.subnet, { available: false })
      client.setQueryData(queryKeys.devices, [])
      client.setQueryData(queryKeys.health, makeHealth())
      client.setQueryData(queryKeys.healthHistory(20), makeHealthHistory())
      client.setQueryData(queryKeys.diagnostics, report)
      client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory({ count: 1, reports: [report] }))
      client.setQueryData(queryKeys.diagnostic(31), report)
    })

    const link = await screen.findByRole('link', { name: /Open diagnostic report #31/i })
    expect(link).toHaveAttribute('href', '/sentinel/31')

    await user.click(link)
    expect(await screen.findByRole('heading', { level: 2, name: 'Report #31' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'Diagnostic report' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sentinel' })).toHaveAttribute('aria-current', 'page')
  })
})
