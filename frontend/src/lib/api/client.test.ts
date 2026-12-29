import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiRequestError, apiBaseUrl, apiGet } from './client'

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

  it('falls back to a status-based message when an error body is not valid JSON', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('not-json', { status: 503 })))

    await expect(apiGet('health')).rejects.toMatchObject({
      status: 503,
      message: 'The API request failed (503).',
    })
  })

  it('reports invalid successful JSON responses as an API error', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('not-json', {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    })))

    await expect(apiGet('health')).rejects.toMatchObject({
      status: 200,
      code: 'INVALID_RESPONSE',
    })
  })

  it('maps timeout failures to a TIMEOUT error', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(
      new DOMException('The operation was aborted due to timeout', 'TimeoutError'),
    ))

    await expect(apiGet('health')).rejects.toMatchObject({ status: 0, code: 'TIMEOUT' })
  })

  it('does not convert caller cancellations into API failures', async () => {
    const controller = new AbortController()
    controller.abort()
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new DOMException('The operation was aborted.', 'AbortError')))

    await expect(apiGet('health', { signal: controller.signal })).rejects.toMatchObject({ name: 'AbortError' })
    await expect(apiGet('health', { signal: controller.signal })).rejects.not.toBeInstanceOf(ApiRequestError)
  })

  it('maps network failures to API_UNAVAILABLE', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network unavailable')))

    await expect(apiGet('health')).rejects.toMatchObject({ status: 0, code: 'API_UNAVAILABLE' })
  })
})
