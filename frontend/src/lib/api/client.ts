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

function hasErrorName(error: unknown, name: string): boolean {
  return typeof error === 'object'
    && error !== null
    && 'name' in error
    && (error as { name?: unknown }).name === name
}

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
    if (hasErrorName(error, 'TimeoutError')) {
      throw new ApiRequestError('The API request timed out. Try again.', 0, 'TIMEOUT')
    }
    if (hasErrorName(error, 'AbortError')) throw error
    throw new ApiRequestError('The NetScope API could not be reached.', 0, 'API_UNAVAILABLE')
  }

  if (!response.ok) {
    let payload: Partial<ApiErrorResponse> = {}
    try {
      payload = (await response.json()) as Partial<ApiErrorResponse>
    } catch {
      // The response may be empty or not JSON; status remains sufficient context.
    }
    const message = typeof payload.message === 'string' && payload.message.trim()
      ? payload.message
      : `The API request failed (${response.status}).`
    const code = typeof payload.code === 'string' ? payload.code : undefined
    throw new ApiRequestError(message, response.status, code)
  }

  try {
    return (await response.json()) as T
  } catch {
    throw new ApiRequestError('The API returned an invalid response.', response.status, 'INVALID_RESPONSE')
  }
}

export async function apiPost<TResponse, TBody = unknown>(
  path: string,
  body?: TBody,
  options: { signal?: AbortSignal } = {},
): Promise<TResponse> {
  const normalizedPath = path.replace(/^\/+/, '')
  const signal = options.signal
    ? AbortSignal.any([options.signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)])
    : AbortSignal.timeout(REQUEST_TIMEOUT_MS)
  let response: Response
  try {
    response = await fetch(`${apiBaseUrl}/${normalizedPath}`, {
      method: 'POST',
      headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    })
  } catch (error) {
    if (hasErrorName(error, 'TimeoutError')) throw new ApiRequestError('The API request timed out. Try again.', 0, 'TIMEOUT')
    if (hasErrorName(error, 'AbortError')) throw error
    throw new ApiRequestError('The NetScope API could not be reached.', 0, 'API_UNAVAILABLE')
  }
  if (!response.ok) {
    let payload: Partial<ApiErrorResponse> = {}
    try { payload = (await response.json()) as Partial<ApiErrorResponse> } catch { /* status is sufficient */ }
    const message = typeof payload.message === 'string' && payload.message.trim()
      ? payload.message : `The API request failed (${response.status}).`
    throw new ApiRequestError(message, response.status, typeof payload.code === 'string' ? payload.code : undefined)
  }
  try { return (await response.json()) as TResponse } catch {
    throw new ApiRequestError('The API returned an invalid response.', response.status, 'INVALID_RESPONSE')
  }
}
