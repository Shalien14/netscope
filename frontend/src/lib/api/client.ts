import type { ApiErrorResponse } from '../../types/api'

export class ApiRequestError extends Error {
  readonly status: number
  readonly code?: string

  constructor(message: string, status: number, code?: string) {
    super(message)
    this.name = 'ApiRequestError'
    this.status = status
    this.code = code
  }
}

const configuredBase = import.meta.env.VITE_API_BASE_URL?.trim()
export const apiBaseUrl = (configuredBase || '/api/v1').replace(/\/+$/, '')
const REQUEST_TIMEOUT_MS = 12_000

export async function apiGet<T>(
  path: string,
  options: { signal?: AbortSignal } = {},
): Promise<T> {
  const normalizedPath = path.replace(/^\/+/, '')
  const signal = options.signal
    ? AbortSignal.any([options.signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)])
    : AbortSignal.timeout(REQUEST_TIMEOUT_MS)

  let response: Response
  try {
    response = await fetch(`${apiBaseUrl}/${normalizedPath}`, {
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal,
    })
  } catch (error) {
    if (error instanceof DOMException && error.name === 'TimeoutError') {
      throw new ApiRequestError('The API request timed out. Try again.', 0, 'TIMEOUT')
    }
    if (error instanceof DOMException && error.name === 'AbortError') throw error
    throw new ApiRequestError('The NetScope API could not be reached.', 0, 'API_UNAVAILABLE')
  }

  if (!response.ok) {
    let payload: Partial<ApiErrorResponse> = {}
    try {
      payload = (await response.json()) as Partial<ApiErrorResponse>
    } catch {
      // The response may be empty or not JSON; status remains sufficient context.
    }
    throw new ApiRequestError(
      payload.message || `The API request failed (${response.status}).`,
      response.status,
      payload.code,
    )
  }

  return (await response.json()) as T
}
