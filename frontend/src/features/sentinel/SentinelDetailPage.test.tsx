import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SentinelDetailPage } from './SentinelDetailPage'
import { createTestQueryClient, makeEvidence, makeFinding, makeReport } from '../../test/fixtures'
import type { DiagnosticReportResponse } from '../../types/api'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderDetail(path: string) {
  const client = createTestQueryClient()
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/sentinel/:reportId" element={<SentinelDetailPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('SentinelDetailPage', () => {
  it('loads a diagnostic report by ID and renders findings and evidence', async () => {
    const report = makeReport({
      reportId: 31,
      summary: 'External connectivity may be impaired.',
      findings: [
        makeFinding({
          id: 'SNTL-UPSTREAM-01',
          severity: 'CRITICAL',
          confidence: 'HIGH',
          category: 'CONNECTIVITY',
          title: 'Possible upstream issue',
          explanation: 'The gateway responded while external probes did not.',
          supportingEvidence: [makeEvidence({ source: 'Gateway probe', observation: 'Gateway reachable' })],
          recommendedNextAction: 'Review upstream connectivity.',
        }),
        makeFinding({
          id: 'SNTL-INFO-02',
          severity: 'INFO',
          confidence: 'LOW',
          category: 'CONTEXT',
          title: 'Evidence age note',
          explanation: 'Evidence was collected during the latest monitoring cycle.',
          supportingEvidence: [],
          recommendedNextAction: 'No action required.',
        }),
      ],
    })
    let resolveFetch: ((response: Response) => void) | undefined
    const fetchMock = vi.fn().mockReturnValue(new Promise<Response>((resolve) => { resolveFetch = resolve }))
    vi.stubGlobal('fetch', fetchMock)

    renderDetail('/sentinel/31')
    expect(screen.getByText('Loading diagnostic report #31')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Back to Sentinel/i })).toHaveAttribute('href', '/sentinel')

    resolveFetch?.(jsonResponse(report))
    expect(await screen.findByRole('heading', { name: 'Report #31' })).toBeInTheDocument()
    expect(screen.getByText('External connectivity may be impaired.')).toBeInTheDocument()
    expect(screen.getByText('Possible upstream issue')).toBeInTheDocument()
    expect(screen.getByText('The gateway responded while external probes did not.')).toBeInTheDocument()
    expect(screen.getByText('Review upstream connectivity.')).toBeInTheDocument()
    expect(screen.getByText('Gateway probe')).toBeInTheDocument()
    expect(screen.getByText('Gateway reachable')).toBeInTheDocument()
    expect(screen.getByText('Evidence age note')).toBeInTheDocument()
    expect(screen.getByText('No supporting evidence was reported for this finding.')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock).toHaveBeenCalledWith(
      expect.stringMatching(/\/diagnostics\/31$/),
      expect.objectContaining({ method: 'GET' }),
    )
  })

  it('shows a not-found state for a missing report ID returned as 404', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({
      code: 'NOT_FOUND',
      message: 'The requested resource was not found.',
      timestamp: '2026-12-01T10:24:00Z',
    }, 404))
    vi.stubGlobal('fetch', fetchMock)

    renderDetail('/sentinel/999')
    expect(await screen.findByText('Report not found')).toBeInTheDocument()
    expect(screen.getByText(/ID #999/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Return to Sentinel' })).toHaveAttribute('href', '/sentinel')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('validates invalid report IDs without calling the API', () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)

    renderDetail('/sentinel/not-a-number')
    expect(screen.getByText('Invalid report ID')).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('handles empty findings in a detail report', async () => {
    const report = makeReport({ reportId: 33, findingCount: 0, findings: [], summary: 'No issues detected.' })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse(report)))

    renderDetail('/sentinel/33')
    expect(await screen.findByText('No findings in this report')).toBeInTheDocument()
  })

  it('shows a request error and retries the diagnostic detail request', async () => {
    const user = userEvent.setup()
    const report: DiagnosticReportResponse = makeReport({ reportId: 31 })
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(new TypeError('network unavailable'))
      .mockRejectedValueOnce(new TypeError('network unavailable'))
      .mockResolvedValueOnce(jsonResponse(report))
    vi.stubGlobal('fetch', fetchMock)

    renderDetail('/sentinel/31')
    expect(await screen.findByText('Report unavailable')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    await user.click(screen.getByRole('button', { name: /Try again/ }))
    expect(await screen.findByRole('heading', { name: 'Report #31' })).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })
})
