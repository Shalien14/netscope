import { afterEach, describe, expect, it, vi } from 'vitest'
import { apiBaseUrl, apiGet } from './client'

afterEach(() => vi.unstubAllGlobals())

describe('apiGet', () => {
  it('uses the configured local API base and sends a typed JSON GET', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ apiStatus: 'UP' }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiGet<{ apiStatus: string }>('system')).resolves.toEqual({ apiStatus: 'UP' })
    expect(fetchMock).toHaveBeenCalledWith(`${apiBaseUrl}/system`, expect.objectContaining({
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal: expect.any(AbortSignal),
    }))
  })

  it('keeps API error status and safe error body details', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'NOT_FOUND', message: 'The requested resource was not found.', timestamp: '2026-12-01T10:00:00Z',
    }), { status: 404, headers: { 'Content-Type': 'application/json' } })))

    await expect(apiGet('diagnostics')).rejects.toMatchObject({ status: 404, code: 'NOT_FOUND' })
  })
})
