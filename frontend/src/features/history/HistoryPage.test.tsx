import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { RouterProvider, createMemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { HistoryPage } from './HistoryPage'
import {
  HISTORY_LIMIT_OPTIONS,
  historyLimitOptions,
  parseHistoryLimit,
  parseHistoryTab,
} from './historyUrl'
import { SentinelDetailPage } from '../sentinel/SentinelDetailPage'
import { queryKeys } from '../../lib/api/queries'
import {
  createTestQueryClient,
  makeDiagnosticHistory,
  makeFinding,
  makeHealth,
  makeHealthHistory,
  makeReport,
  makeSystem,
} from '../../test/fixtures'
import type { DiagnosticHistoryResponse, HealthHistoryResponse } from '../../types/api'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const olderHealth = makeHealth({
  snapshotId: 13,
  snapshotTimestamp: '2026-12-01T09:52:00Z',
  overallStatus: 'HEALTHY',
  networkQuality: 'GOOD',
  gatewayStatus: 'HEALTHY',
})
const latestHealth = makeHealth()
const latestReport = makeReport({
  reportId: 31,
  reportTimestamp: '2026-12-01T10:23:00Z',
  summary: 'External connectivity may be impaired.',
  findings: [
    makeFinding({ id: 'SNTL-1', severity: 'CRITICAL', title: 'Upstream issue' }),
    makeFinding({ id: 'SNTL-2', severity: 'WARNING', title: 'DNS issue' }),
  ],
})
const olderReport = makeReport({
  reportId: 30,
  reportTimestamp: '2026-12-01T09:50:00Z',
  summary: 'Minor informational finding.',
  findings: [makeFinding({ id: 'SNTL-3', severity: 'INFO', title: 'Context note' })],
})

const healthHistory: HealthHistoryResponse = makeHealthHistory({
  count: 2,
  snapshots: [latestHealth, olderHealth],
})
const diagnosticHistory: DiagnosticHistoryResponse = makeDiagnosticHistory({
  count: 2,
  reports: [latestReport, olderReport],
})

function LocationProbe() {
  const location = useLocation()
  return <output data-testid="location-search">{location.search}</output>
}

function renderMemory(
  initialEntries: string[] = ['/history'],
  options: {
    health?: HealthHistoryResponse | null
    diagnostics?: DiagnosticHistoryResponse | null
    withDetailRoute?: boolean
  } = {},
) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  if (options.health !== null) {
    client.setQueryData(queryKeys.healthHistory(20), options.health ?? healthHistory)
  }
  if (options.diagnostics !== null) {
    client.setQueryData(queryKeys.diagnosticHistory(20), options.diagnostics ?? diagnosticHistory)
  }
  const router = createMemoryRouter(
    [
      {
        path: '/history',
        element: (
          <>
            <HistoryPage />
            <LocationProbe />
          </>
        ),
      },
      ...(options.withDetailRoute
        ? [{ path: '/sentinel/:reportId', element: <SentinelDetailPage /> }]
        : []),
    ],
    { initialEntries },
  )
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
  return { router, client }
}

function renderWithMemoryRouter(
  initialEntry: string,
  options: { withDetailRoute?: boolean } = {},
) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  client.setQueryData(queryKeys.healthHistory(20), healthHistory)
  client.setQueryData(queryKeys.diagnosticHistory(20), diagnosticHistory)
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[initialEntry]}>
        {options.withDetailRoute ? (
          <Routes>
            <Route path="/history" element={<HistoryPage />} />
            <Route path="/sentinel/:reportId" element={<SentinelDetailPage />} />
          </Routes>
        ) : (
          <>
            <HistoryPage />
            <LocationProbe />
          </>
        )}
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

/** Parses URL query params and serves history responses honouring `limit`. */
function stubHistoryFetch() {
  const requests: string[] = []
  const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
    const url = new URL(String(input), 'http://localhost')
    requests.push(`${url.pathname}${url.search}`)
    const limit = Number(url.searchParams.get('limit') ?? '20')
    const body = url.pathname.endsWith('/health/history')
      ? makeHealthHistory({ limit, count: 2, snapshots: [latestHealth, olderHealth] })
      : makeDiagnosticHistory({ limit, count: 2, reports: [latestReport, olderReport] })
    return new Response(JSON.stringify(body), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    })
  })
  vi.stubGlobal('fetch', fetchMock)
  return { fetchMock, requests }
}

describe('HistoryPage', () => {
  it('renders combined health snapshots and diagnostic reports newest first', () => {
    renderWithMemoryRouter('/history')

    expect(screen.getByText('Snapshot #14')).toBeInTheDocument()
    expect(screen.getByText('Snapshot #13')).toBeInTheDocument()
    expect(screen.getAllByText('Report #31').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('Report #30').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('HEALTH SNAPSHOT')).toHaveLength(2)
    expect(screen.getAllByText('DIAGNOSTIC REPORT')).toHaveLength(2)
    expect(screen.getAllByText('GOOD').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('ELEVATED').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('CRITICAL').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('External connectivity may be impaired.')).toBeInTheDocument()
    expect(screen.getByText('Minor informational finding.')).toBeInTheDocument()
    expect(document.querySelector('time[datetime="2026-12-01T10:23:00Z"]')).not.toBeNull()
    expect(document.querySelector('time[datetime="2026-12-01T10:22:00Z"]')).not.toBeNull()

    const entries = [...document.querySelectorAll('.history-entry .history-entry-title strong')].map((node) => node.textContent)
    expect(entries).toEqual(['Report #31', 'Snapshot #14', 'Snapshot #13', 'Report #30'])

    expect(screen.getByText(/does not support date-range filters or arbitrary pagination/i)).toBeInTheDocument()
    expect(screen.getByText(/20 health snapshots and 20 diagnostic reports/i)).toBeInTheDocument()
    // Fewer records than the limit are clearly explained.
    expect(screen.getByText(/Returned 2 of up to 20 health snapshots and 2 of up to 20 diagnostic reports/i)).toBeInTheDocument()
    expect(screen.getByText(/Fewer records exist than the selected limit of 20/i)).toBeInTheDocument()
  })

  it('offers a limit selector with 20 as the default and preset options', () => {
    renderWithMemoryRouter('/history')

    expect(HISTORY_LIMIT_OPTIONS).toEqual([10, 20, 50, 100])
    const select = screen.getByLabelText('Records per endpoint')
    expect(select).toHaveValue('20')
    expect([...select.querySelectorAll('option')].map((option) => option.value)).toEqual(['10', '20', '50', '100'])
    expect(select).toHaveAccessibleDescription(/does not support date-range filters/i)
    expect(screen.queryByText(/Fewer health snapshots exist/i)).not.toBeInTheDocument()
  })

  it('stores a changed limit in the URL and requests the new limit from the API', async () => {
    const { fetchMock } = stubHistoryFetch()
    const user = userEvent.setup()
    const { router } = renderMemory(['/history'], { health: null, diagnostics: null })
    await waitFor(() => expect(fetchMock).toHaveBeenCalled())
    expect(router.state.location.search).toBe('')

    await user.selectOptions(screen.getByLabelText('Records per endpoint'), '50')

    await waitFor(() => expect(router.state.location.search).toBe('?limit=50'))
    expect(screen.getByLabelText('Records per endpoint')).toHaveValue('50')
    expect(screen.getByText(/50 health snapshots and 50 diagnostic reports/i)).toBeInTheDocument()
    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        expect.stringContaining('/api/v1/health/history?limit=50'),
        expect.anything(),
      )
      expect(fetchMock).toHaveBeenCalledWith(
        expect.stringContaining('/api/v1/diagnostics/history?limit=50'),
        expect.anything(),
      )
    })

    // Returning to the default removes the parameter from the URL.
    await user.selectOptions(screen.getByLabelText('Records per endpoint'), '20')
    await waitFor(() => expect(router.state.location.search).toBe(''))
  })

  it('restores limit and tab from a shared URL and clamps invalid limits', async () => {
    const { fetchMock, requests } = stubHistoryFetch()
    renderMemory(['/history?limit=50&tab=health'], { health: null, diagnostics: null })

    expect(screen.getByLabelText('Records per endpoint')).toHaveValue('50')
    expect(screen.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByText('DIAGNOSTIC REPORT')).not.toBeInTheDocument()
    await waitFor(() => {
      expect(requests).toContain('/api/v1/health/history?limit=50')
      expect(requests).toContain('/api/v1/diagnostics/history?limit=50')
    })
    expect(fetchMock).toHaveBeenCalledWith(expect.stringContaining('limit=50'), expect.anything())
  })

  it('clamps out-of-range limits and displays non-preset valid limits as an option', () => {
    renderMemory(['/history?limit=250'], { health: null, diagnostics: null })
    expect(screen.getByLabelText('Records per endpoint')).toHaveValue('100')

    cleanup()
    renderMemory(['/history?limit=0'], { health: null, diagnostics: null })
    expect(screen.getByLabelText('Records per endpoint')).toHaveValue('1')

    cleanup()
    renderMemory(['/history?limit=bogus'], { health: null, diagnostics: null })
    expect(screen.getByLabelText('Records per endpoint')).toHaveValue('20')

    cleanup()
    renderMemory(['/history?limit=37&tab=unknown'], { health: null, diagnostics: null })
    const select = screen.getByLabelText('Records per endpoint')
    expect(select).toHaveValue('37')
    expect([...select.querySelectorAll('option')].map((option) => option.value)).toEqual(['10', '20', '37', '50', '100'])
    expect(screen.getByRole('tab', { name: 'All history' })).toHaveAttribute('aria-selected', 'true')

    expect(parseHistoryLimit(null)).toBe(20)
    expect(parseHistoryLimit('')).toBe(20)
    expect(parseHistoryLimit(' 12 ')).toBe(12)
    expect(parseHistoryLimit('12.5')).toBe(20)
    expect(parseHistoryLimit('-5')).toBe(1)
    expect(parseHistoryLimit('101')).toBe(100)
    expect(parseHistoryTab('diagnostics')).toBe('diagnostics')
    expect(parseHistoryTab('nope')).toBe('all')
    expect(historyLimitOptions(37)).toEqual([10, 20, 37, 50, 100])
  })

  it('syncs tab changes to the URL without triggering duplicate requests and supports back/forward', async () => {
    const { fetchMock } = stubHistoryFetch()
    const user = userEvent.setup()
    const { router } = renderMemory(['/history'], { health: null, diagnostics: null })
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))
    expect(router.state.location.search).toBe('')

    await user.click(screen.getByRole('tab', { name: 'Health history' }))
    await waitFor(() => expect(router.state.location.search).toBe('?tab=health'))
    expect(screen.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getAllByText('HEALTH SNAPSHOT')).toHaveLength(2)
    expect(screen.queryByText('DIAGNOSTIC REPORT')).not.toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Diagnostic history' }))
    await waitFor(() => expect(router.state.location.search).toBe('?tab=diagnostics'))
    expect(screen.queryByText('HEALTH SNAPSHOT')).not.toBeInTheDocument()
    expect(screen.getAllByText('DIAGNOSTIC REPORT')).toHaveLength(2)

    // Switching tabs filters records already loaded; neither endpoint is fetched again.
    expect(fetchMock).toHaveBeenCalledTimes(2)

    await router.navigate(-1)
    await waitFor(() => {
      expect(screen.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    })
    expect(router.state.location.search).toBe('?tab=health')

    await router.navigate(-1)
    await waitFor(() => {
      expect(screen.getByRole('tab', { name: 'All history' })).toHaveAttribute('aria-selected', 'true')
    })
    expect(router.state.location.search).toBe('')
    expect(screen.getByText('Snapshot #14')).toBeInTheDocument()
    expect(screen.getAllByText('DIAGNOSTIC REPORT')).toHaveLength(2)

    await router.navigate(1)
    await waitFor(() => {
      expect(screen.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    })
    expect(fetchMock).toHaveBeenCalledTimes(2)

    // Selected limit combines with the tab in the URL.
    await user.selectOptions(screen.getByLabelText('Records per endpoint'), '10')
    await waitFor(() => expect(router.state.location.search).toBe('?tab=health&limit=10'))
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(4))
    expect(screen.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
  })

  it('supports roving tab focus with arrow, Home, and End keys', async () => {
    const user = userEvent.setup()
    renderWithMemoryRouter('/history')

    const allTab = screen.getByRole('tab', { name: 'All history' })
    const healthTab = screen.getByRole('tab', { name: 'Health history' })
    const diagnosticsTab = screen.getByRole('tab', { name: 'Diagnostic history' })
    expect(allTab).toHaveAttribute('tabindex', '0')
    expect(healthTab).toHaveAttribute('tabindex', '-1')
    expect(diagnosticsTab).toHaveAttribute('tabindex', '-1')

    allTab.focus()
    await user.keyboard('{ArrowRight}')
    expect(healthTab).toHaveFocus()
    expect(healthTab).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByTestId('location-search')).toHaveTextContent('?tab=health')

    await user.keyboard('{End}')
    expect(diagnosticsTab).toHaveFocus()
    expect(diagnosticsTab).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByTestId('location-search')).toHaveTextContent('?tab=diagnostics')

    await user.keyboard('{ArrowRight}')
    expect(allTab).toHaveFocus()
    expect(screen.getByTestId('location-search')).toHaveTextContent('')

    await user.keyboard('{ArrowLeft}')
    expect(diagnosticsTab).toHaveFocus()

    await user.keyboard('{Home}')
    expect(allTab).toHaveFocus()
    expect(allTab).toHaveAttribute('aria-selected', 'true')
  })

  it('shows empty states for each history filter when no records exist', async () => {
    const user = userEvent.setup()
    renderMemory(['/history'], { health: makeHealthHistory(), diagnostics: makeDiagnosticHistory() })

    expect(screen.getByText('No history yet')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Health history' }))
    expect(screen.getByText('No health snapshots yet')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Diagnostic history' }))
    expect(screen.getByText('No diagnostic reports yet')).toBeInTheDocument()
  })

  it('keeps available health history visible when diagnostic history fails', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.healthHistory(20), healthHistory)
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <HistoryPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('Diagnostic history unavailable')).toBeInTheDocument()
    expect(screen.getByText('Snapshot #14')).toBeInTheDocument()
    expect(screen.queryByText('No history yet')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again: Diagnostic history unavailable' })).toBeInTheDocument()
  })

  it('keeps diagnostic entries out of the health tab even when only that tab is shown', async () => {
    const user = userEvent.setup()
    renderMemory(['/history?tab=health'])

    expect(screen.getAllByText('HEALTH SNAPSHOT')).toHaveLength(2)
    expect(screen.queryByText('DIAGNOSTIC REPORT')).not.toBeInTheDocument()
    // Combined-only fewer-records wording is replaced by health-specific wording.
    expect(screen.getByText(/Fewer health snapshots exist than the selected limit of 20/i)).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Diagnostic history' }))
    expect(screen.getAllByText('DIAGNOSTIC REPORT')).toHaveLength(2)
    expect(screen.getByText(/Fewer diagnostic reports exist than the selected limit of 20/i)).toBeInTheDocument()
  })

  it('navigates from a diagnostic history entry to the Sentinel detail route', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(latestReport), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    })))
    const user = userEvent.setup()
    renderWithMemoryRouter('/history', { withDetailRoute: true })

    const reportEntry = screen.getByText('Report #31').closest('article')
    if (!reportEntry) throw new Error('Report entry not found')
    const openReport = within(reportEntry).getByRole('link', { name: /Open report/i })
    expect(openReport).toHaveAttribute('href', '/sentinel/31')

    await user.click(openReport)
    expect(await screen.findByRole('heading', { name: 'Report #31' })).toBeInTheDocument()
    expect(screen.getByText('Upstream issue')).toBeInTheDocument()
  })
})
