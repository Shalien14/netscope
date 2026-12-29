export const SUPPORTED_EVENT_VERSION = 1

export const NETSCOPE_EVENT_NAMES = [
  'device.status.changed',
  'sentinel.report.published',
  'resync.required',
] as const

export type NetScopeEventName = (typeof NETSCOPE_EVENT_NAMES)[number]

export interface DeviceStatusChangedPayload {
  deviceId: string
  previousStatus: string
  currentStatus: string
  consecutiveFailures: number
  evaluatedAt: string
}

export interface SentinelReportPublishedPayload {
  reportId: number
  findingCount: number
}

export interface ResyncRequiredPayload {
  reason: string
  requestedLastEventId: number | null
  oldestRetainedSequence: number | null
  latestSequence: number
}

export interface NetScopeEventEnvelope<TPayload = Record<string, unknown>> {
  version: number
  type: string
  sequence: number
  eventId: string
  occurredAt: string
  payload: TPayload
}

/**
 * Parses and validates the versioned JSON envelope carried by a named SSE frame.
 * Malformed JSON, an unexpected version, a mismatched event type, or a non-object
 * payload is ignored so one bad frame can never disturb the live connection.
 */
export function parseEventEnvelope<TPayload = Record<string, unknown>>(
  raw: unknown,
  expectedType: NetScopeEventName,
): NetScopeEventEnvelope<TPayload> | null {
  if (typeof raw !== 'string' || raw.length === 0) return null
  let parsed: unknown
  try {
    parsed = JSON.parse(raw)
  } catch {
    return null
  }
  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) return null
  const envelope = parsed as Record<string, unknown>
  if (envelope.version !== SUPPORTED_EVENT_VERSION) return null
  if (typeof envelope.type !== 'string' || envelope.type !== expectedType) return null
  if (typeof envelope.sequence !== 'number' || !Number.isFinite(envelope.sequence)) return null
  if (typeof envelope.eventId !== 'string' || typeof envelope.occurredAt !== 'string') return null
  const payload = envelope.payload
  if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) return null
  return envelope as unknown as NetScopeEventEnvelope<TPayload>
}
