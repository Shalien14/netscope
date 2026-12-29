import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SentinelPage } from './SentinelPage'
import { queryKeys } from '../../lib/api/queries'
import {
  createTestQueryClient,
  makeDiagnosticHistory,
  makeEvidence,
  makeFinding,
  makeReport,
  makeSystem,
} from '../../test/fixtures'
import type { DiagnosticHistoryResponse, DiagnosticReportResponse } from '../../types/api'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderSentinel(
  latest: DiagnosticReportResponse | undefined,
  history: DiagnosticHistoryResponse = makeDiagnosticHistory(),
) {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  if (latest) client.setQueryData(queryKeys.diagnostics, latest)
  client.setQueryData(queryKeys.diagnosticHistory(20), history)
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <SentinelPage />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

function metricCard(label: string): HTMLElement {
  const labelElement = screen.getByText(label, { selector: '.metric-label' })
  const card = labelElement.closest('article')
  if (!card) throw new Error(`Metric card not found for ${label}`)
  return card
}

describe('SentinelPage', () => {
  it('renders the latest report, severity counts, multiple findings, evidence, and report links', () => {
    const report = makeReport({
      reportId: 31,
      summary: 'DNS resolution is failing.',
      findings: [
        makeFinding({
          id: 'SNTL-DNS-01',
          severity: 'CRITICAL',
          confidence: 'HIGH',
          category: 'DNS',
          title: 'DNS resolution issue',
          explanation: 'Configured DNS checks failed.',
          supportingEvidence: [makeEvidence({ source: 'DNS probe', observation: '2 hostnames failed' })],
          recommendedNextAction: 'Check the configured resolver.',
        }),
        makeFinding({
          id: 'SNTL-GW-01',
          severity: 'WARNING',
          confidence: 'MEDIUM',
          category: 'GATEWAY',
          title: 'Gateway latency elevated',
          explanation: 'Gateway latency exceeded the configured threshold.',
          supportingEvidence: [],
          recommendedNextAction: 'Inspect local gateway load.',
        }),
        makeFinding({
          id: 'SNTL-INFO-01',
          severity: 'INFO',
          confidence: 'LOW',
          category: 'CONTEXT',
          title: 'Monitoring context',
          explanation: 'Monitoring ran on schedule.',
          supportingEvidence: [],
          recommendedNextAction: 'No action required.',
        }),
      ],
    })
    const older = makeReport({ reportId: 30, reportTimestamp: '2026-12-01T09:52:00Z' })
    renderSentinel(report, makeDiagnosticHistory({ count: 2, reports: [report, older] }))

    expect(within(metricCard('Total findings')).getByText('3')).toBeInTheDocument()
    expect(within(metricCard('Critical')).getByText('1')).toBeInTheDocument()
    expect(within(metricCard('Warning')).getByText('1')).toBeInTheDocument()
    expect(within(metricCard('Informational')).getByText('1')).toBeInTheDocument()

    expect(screen.getByText('SENTINEL DIAGNOSTICS · REPORT #31')).toBeInTheDocument()
    expect(screen.getAllByText('DNS resolution is failing.').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('DNS resolution issue')).toBeInTheDocument()
    expect(screen.getByText('Gateway latency elevated')).toBeInTheDocument()
    expect(screen.getByText('Monitoring context')).toBeInTheDocument()
    expect(screen.getAllByText('CRITICAL').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('WARNING').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('INFO').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('HIGH').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('MEDIUM').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('LOW').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('DNS').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('Configured DNS checks failed.')).toBeInTheDocument()
    expect(screen.getByText('Check the configured resolver.')).toBeInTheDocument()
    expect(screen.getByText('DNS probe')).toBeInTheDocument()
    expect(screen.getByText('2 hostnames failed')).toBeInTheDocument()
    expect(screen.getAllByText('No supporting evidence was reported for this finding.')).toHaveLength(2)
    expect(document.querySelector('time[datetime="2026-12-01T10:22:00Z"]')).not.toBeNull()

    const detailLink = screen.getByRole('link', { name: /Open report details/i })
    expect(detailLink).toHaveAttribute('href', '/sentinel/31')
    expect(screen.getByRole('link', { name: /Report #31/ })).toHaveAttribute('href', '/sentinel/31')
    expect(screen.getByRole('link', { name: /Report #30/ })).toHaveAttribute('href', '/sentinel/30')
  })

  it('renders evidence entries that share a source and timestamp without duplicate-key warnings', () => {
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})
    const observedAt = '2026-12-29T08:36:11.106641Z'
    const report = makeReport({
      reportId: 33,
      findings: [
        makeFinding({
          supportingEvidence: [
            makeEvidence({ source: 'Network health snapshot', observation: 'gatewayStatus=HEALTHY', observedAt }),
            makeEvidence({ source: 'Network health snapshot', observation: 'internetStatus=UNAVAILABLE', observedAt }),
          ],
        }),
      ],
    })
    renderSentinel(report, makeDiagnosticHistory({ count: 1, reports: [report] }))

    expect(screen.getByText('gatewayStatus=HEALTHY')).toBeInTheDocument()
    expect(screen.getByText('internetStatus=UNAVAILABLE')).toBeInTheDocument()
    expect(consoleError).not.toHaveBeenCalled()
    consoleError.mockRestore()
  })

  it('handles empty findings and missing optional evidence text', () => {
    const report = makeReport({
      reportId: 32,
      findingCount: 0,
      findings: [],
      summary: 'No issues detected.',
    })
    renderSentinel(report, makeDiagnosticHistory({ count: 1, reports: [report] }))

    expect(within(metricCard('Total findings')).getByText('0')).toBeInTheDocument()
    expect(within(metricCard('Critical')).getByText('0')).toBeInTheDocument()
    expect(screen.getByText('No findings in this report')).toBeInTheDocument()
    expect(screen.getByText('No findings')).toBeInTheDocument()
  })

  it('shows an empty state when no diagnostic report exists yet', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'NOT_FOUND',
      message: 'The requested resource was not found.',
      timestamp: '2026-12-01T10:24:00Z',
    }), { status: 404, headers: { 'Content-Type': 'application/json' } })))
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory())
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <SentinelPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('No diagnostic report available')).toBeInTheDocument()
    expect(screen.getByText('No diagnostic history yet')).toBeInTheDocument()
  })

  it('shows an API unavailable state when the latest report request fails', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const client = createTestQueryClient()
    client.setQueryData(queryKeys.diagnosticHistory(20), makeDiagnosticHistory())
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <SentinelPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('Diagnostic data unavailable')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Try again/ })).toBeInTheDocument()
  })
})
