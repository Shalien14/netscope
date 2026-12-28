import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiConnectionStatus } from './ApiConnectionStatus'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

describe('ApiConnectionStatus', () => {
  it('reports unavailable when the system endpoint cannot be reached', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: Infinity } } })
    render(<QueryClientProvider client={client}><ApiConnectionStatus /></QueryClientProvider>)

    expect(await screen.findByText('API unavailable')).toBeInTheDocument()
  })
})
