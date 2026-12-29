import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { HistoryPage } from './HistoryPage'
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

function renderHistory(
  health: HealthHistoryResponse = healthHistory,
  diagnostics: DiagnosticHistoryResponse = diagnosticHistory,
  options: { withDetailRoute?: boolean } = {},
) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  client.setQueryData(queryKeys.healthHistory(20), health)
  client.setQueryData(queryKeys.diagnosticHistory(20), diagnostics)
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/history']}>
        {options.withDetailRoute ? (
          <Routes>
            <Route path="/history" element={<HistoryPage />} />
            <Route path="/sentinel/:reportId" element={<SentinelDetailPage />} />
          </Routes>
        ) : (
          <HistoryPage />
        )}
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('HistoryPage', () => {
  it('renders combined health snapshots and diagnostic reports newest first', () => {
    renderHistory()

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
  })

  it('filters between all history, health history, and diagnostic history tabs', async () => {
    const user = userEvent.setup()
    renderHistory()

    await user.click(screen.getByRole('tab', { name: 'Health history' }))
    expect(screen.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByText('Snapshot #14')).toBeInTheDocument()
    expect(screen.queryByText('Snapshot #13')).toBeInTheDocument()
    expect(screen.queryByText('DIAGNOSTIC REPORT')).not.toBeInTheDocument()
    expect(screen.queryByText('External connectivity may be impaired.')).not.toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Diagnostic history' }))
    expect(screen.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByText('Snapshot #14')).not.toBeInTheDocument()
    expect(screen.getAllByText('DIAGNOSTIC REPORT')).toHaveLength(2)
    expect(screen.getByText('External connectivity may be impaired.')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'All history' }))
    expect(screen.getByText('Snapshot #14')).toBeInTheDocument()
    expect(screen.getAllByText('DIAGNOSTIC REPORT')).toHaveLength(2)
  })

  it('shows empty states for each history filter when no records exist', async () => {
    const user = userEvent.setup()
    renderHistory(makeHealthHistory(), makeDiagnosticHistory())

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
  })

  it('navigates from a diagnostic history entry to the Sentinel detail route', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(latestReport), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    })))
    const user = userEvent.setup()
    renderHistory(healthHistory, diagnosticHistory, { withDetailRoute: true })

    const reportEntry = screen.getByText('Report #31').closest('article')
    if (!reportEntry) throw new Error('Report entry not found')
    const openReport = within(reportEntry).getByRole('link', { name: /Open report/i })
    expect(openReport).toHaveAttribute('href', '/sentinel/31')

    await user.click(openReport)
    expect(await screen.findByRole('heading', { name: 'Report #31' })).toBeInTheDocument()
    expect(screen.getByText('Upstream issue')).toBeInTheDocument()
  })
})
