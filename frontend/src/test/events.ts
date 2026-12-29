import type {
  DeviceStatusChangedPayload,
  NetScopeEventEnvelope,
  NetScopeEventName,
  ResyncRequiredPayload,
  SentinelReportPublishedPayload,
} from '../lib/events/events'

let sequence = 0

export function makeEventEnvelope<T>(
  type: NetScopeEventName,
  payload: T,
  overrides: Partial<NetScopeEventEnvelope<T>> = {},
): NetScopeEventEnvelope<T> {
  sequence += 1
  return {
    version: 1,
    type,
    sequence,
    eventId: `00000000-0000-4000-8000-${String(sequence).padStart(12, '0')}`,
    occurredAt: '2026-12-01T10:30:00Z',
    payload,
    ...overrides,
  }
}

export function makeDeviceStatusEnvelope(
  overrides: Partial<DeviceStatusChangedPayload> = {},
): NetScopeEventEnvelope<DeviceStatusChangedPayload> {
  return makeEventEnvelope('device.status.changed', {
    deviceId: '11111111-1111-4111-8111-111111111111',
    previousStatus: 'ONLINE',
    currentStatus: 'OFFLINE',
    consecutiveFailures: 3,
    evaluatedAt: '2026-12-01T10:30:00Z',
    ...overrides,
  })
}

export function makeSentinelReportEnvelope(
  overrides: Partial<SentinelReportPublishedPayload> = {},
): NetScopeEventEnvelope<SentinelReportPublishedPayload> {
  return makeEventEnvelope('sentinel.report.published', {
    reportId: 32,
    findingCount: 1,
    ...overrides,
  })
}

export function makeResyncEnvelope(
  overrides: Partial<ResyncRequiredPayload> = {},
): NetScopeEventEnvelope<ResyncRequiredPayload> {
  return makeEventEnvelope('resync.required', {
    reason: 'REPLAY_UNAVAILABLE',
    requestedLastEventId: 1,
    oldestRetainedSequence: 10,
    latestSequence: 20,
    ...overrides,
  })
}
