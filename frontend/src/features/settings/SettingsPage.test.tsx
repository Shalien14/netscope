import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router'
import { SettingsPage } from './SettingsPage'
import { createTestQueryClient } from '../../test/fixtures'
import { queryKeys } from '../../lib/api/queries'
import type { SystemManagementResponse } from '../../types/api'

const running: SystemManagementResponse = {
  state: 'RUNNING', backendStatus: 'RUNNING', collectorStatus: 'RUNNING',
  startedAt: '2026-12-01T10:00:00Z', lastSuccessfulStartupAt: '2026-12-01T10:00:00Z',
  detail: 'NetScope runtime is operational.',
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderSettings() {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.systemManagement, running)
  return render(<QueryClientProvider client={client}><MemoryRouter><SettingsPage /></MemoryRouter></QueryClientProvider>)
}

describe('SettingsPage system management', () => {
  it('shows backend and collector status and requires reset confirmation text', () => {
    renderSettings()
    expect(screen.getByText('Backend status')).toBeInTheDocument()
    expect(screen.getByText('Collector status')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /reset all data/i }))
    const confirm = screen.getByRole('button', { name: /confirm reset/i })
    expect(confirm).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Reset confirmation'), { target: { value: 'RESET' } })
    expect(confirm).toBeEnabled()
  })

  it('opens restart confirmation and can be cancelled', () => {
    renderSettings()
    fireEvent.click(screen.getByRole('button', { name: /^restart$/i }))
    expect(screen.getByRole('heading', { name: /restart the netscope backend/i })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('heading', { name: /restart the netscope backend/i })).not.toBeInTheDocument()
  })

  it('refreshes backend status after a restart mutation fails', async () => {
    const stopped: SystemManagementResponse = {
      ...running,
      state: 'STOPPED',
      backendStatus: 'STOPPED',
      collectorStatus: 'STOPPED',
      detail: 'NetScope runtime is stopped.',
    }
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ message: 'restart failed' }), { status: 500 }))
      .mockResolvedValueOnce(new Response(JSON.stringify(stopped), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    renderSettings()
    fireEvent.click(screen.getByRole('button', { name: /^restart$/i }))
    fireEvent.click(screen.getByRole('button', { name: /confirm restart/i }))

    await waitFor(() => expect(screen.getAllByText('STOPPED')).toHaveLength(2))
    expect(screen.getByRole('alert')).toHaveTextContent(/could not be completed/i)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(fetchMock.mock.calls[0][0]).toContain('/system/management/restart')
    expect(fetchMock.mock.calls[1][0]).toContain('/system/management/status')
  })
})
