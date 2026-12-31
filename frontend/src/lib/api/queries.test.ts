import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiRequestError, apiBaseUrl } from './client'
import {
  diagnosticHistoryQuery,
  diagnosticQuery,
  healthHistoryQuery,
  healthQuery,
  normalizeHistoryLimit,
  queryKeys,
  retryQuery,
  shouldRetryQuery,
} from './queries'
import { createTestQueryClient, makeReport } from '../../test/fixtures'

afterEach(() => vi.unstubAllGlobals())

function jsonResponse(body: unknown) {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('query keys and history factories', () => {
  it('builds distinct parameterized history and diagnostic keys', () => {
    expect(queryKeys.healthHistory(10)).not.toEqual(queryKeys.healthHistory(20))
    expect(queryKeys.healthHistory(10)).toEqual(['health', 'history', 10])
    expect(queryKeys.diagnosticHistory(5)).toEqual(['diagnostics', 'history', 5])
    expect(queryKeys.diagnostic(31)).toEqual(['diagnostics', 'detail', 31])
    expect(queryKeys.healthHistory(10).slice(0, 2)).toEqual(queryKeys.healthHistory(20).slice(0, 2))
  })

  it('normalizes history limits to the documented API bounds', () => {
    expect(normalizeHistoryLimit(0)).toBe(1)
    expect(normalizeHistoryLimit(-5)).toBe(1)
    expect(normalizeHistoryLimit(500)).toBe(100)
    expect(normalizeHistoryLimit(12.8)).toBe(12)
    expect(normalizeHistoryLimit(Number.NaN)).toBe(20)
    expect(normalizeHistoryLimit()).toBe(20)
  })

  it('requests health history with the configured limit', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({ limit: 50, count: 0, snapshots: [] }))
    vi.stubGlobal('fetch', fetchMock)
    const client = createTestQueryClient()

    await client.fetchQuery(healthHistoryQuery(50))

    expect(fetchMock).toHaveBeenCalledWith(
      `${apiBaseUrl}/health/history?limit=50`,
      expect.objectContaining({ method: 'GET' }),
    )
  })

  it('requests diagnostic history with the configured limit', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({ limit: 5, count: 0, reports: [] }))
    vi.stubGlobal('fetch', fetchMock)
    const client = createTestQueryClient()

    await client.fetchQuery(diagnosticHistoryQuery(5))

    expect(fetchMock).toHaveBeenCalledWith(
      `${apiBaseUrl}/diagnostics/history?limit=5`,
      expect.objectContaining({ method: 'GET' }),
    )
  })

  it('creates an enabled diagnostic detail query for positive report IDs', async () => {
    const report = makeReport({ reportId: 31 })
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(report))
    vi.stubGlobal('fetch', fetchMock)
    const client = createTestQueryClient()
    const options = diagnosticQuery(31)

    expect(options.queryKey).toEqual(['diagnostics', 'detail', 31])
    expect(options.enabled).toBe(true)

    const data = await client.fetchQuery(options)
    expect(data).toEqual(report)
    expect(fetchMock).toHaveBeenCalledWith(
      `${apiBaseUrl}/diagnostics/31`,
      expect.objectContaining({ method: 'GET' }),
    )
  })

  it('disables diagnostic detail queries for invalid IDs', () => {
    expect(diagnosticQuery(0).enabled).toBe(false)
    expect(diagnosticQuery(-3).enabled).toBe(false)
    expect(diagnosticQuery(1.5).enabled).toBe(false)
  })

  it('does not retry normal 4xx responses, including 404', () => {
    const notFound = new ApiRequestError('The requested resource was not found.', 404, 'NOT_FOUND')
    const badRequest = new ApiRequestError('Invalid limit.', 400, 'BAD_REQUEST')
    const serverError = new ApiRequestError('Server failure.', 500)
    const networkError = new ApiRequestError('Unavailable.', 0, 'API_UNAVAILABLE')

    expect(shouldRetryQuery(0, notFound)).toBe(false)
    expect(shouldRetryQuery(0, badRequest)).toBe(false)
    expect(shouldRetryQuery(0, serverError)).toBe(true)
    expect(shouldRetryQuery(1, serverError)).toBe(false)
    expect(shouldRetryQuery(0, networkError)).toBe(true)
    expect(shouldRetryQuery(1, networkError)).toBe(false)
    expect(retryQuery(0, notFound)).toBe(false)
    expect(retryQuery(0, new Error('boom'))).toBe(true)
  })

  it('applies the shared retry policy to query factories', () => {
    const notFound = new ApiRequestError('The requested resource was not found.', 404, 'NOT_FOUND')
    const retry = healthQuery().retry as (failureCount: number, error: Error) => boolean
    expect(retry(0, notFound)).toBe(false)
    expect(retry(0, new ApiRequestError('Server failure.', 500))).toBe(true)
    const detailRetry = diagnosticQuery(31).retry as (failureCount: number, error: Error) => boolean
    expect(detailRetry(0, notFound)).toBe(false)
  })

  it('polls latest health every five seconds with a short stale window', () => {
    const query = healthQuery()
    expect(query.queryKey).toEqual(queryKeys.health)
    expect(query.staleTime).toBe(2_000)
    expect(query.refetchInterval).toBe(5_000)
    expect(query.retry).toBe(retryQuery)
  })
})
