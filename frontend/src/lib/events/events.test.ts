import { describe, expect, it } from 'vitest'
import { parseEventEnvelope, SUPPORTED_EVENT_VERSION } from './events'
import {
  makeDeviceStatusEnvelope,
  makeResyncEnvelope,
  makeSentinelReportEnvelope,
} from '../../test/events'

describe('parseEventEnvelope', () => {
  it('accepts valid versioned envelopes for every supported event type', () => {
    for (const envelope of [
      makeDeviceStatusEnvelope(),
      makeSentinelReportEnvelope(),
      makeResyncEnvelope(),
    ]) {
      expect(parseEventEnvelope(JSON.stringify(envelope), envelope.type as 'device.status.changed'))
        .toEqual(envelope)
    }
  })

  it('ignores malformed JSON and non-object payloads', () => {
    expect(parseEventEnvelope('{not json', 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope('', 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope(42, 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope('null', 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope('[]', 'device.status.changed')).toBeNull()
    const envelope = makeDeviceStatusEnvelope()
    expect(parseEventEnvelope(JSON.stringify({ ...envelope, payload: null }), 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope(JSON.stringify({ ...envelope, payload: [] }), 'device.status.changed')).toBeNull()
  })

  it('ignores unexpected envelope versions and mismatched or unknown event types', () => {
    const envelope = makeDeviceStatusEnvelope()
    expect(parseEventEnvelope(
      JSON.stringify({ ...envelope, version: SUPPORTED_EVENT_VERSION + 1 }),
      'device.status.changed',
    )).toBeNull()
    expect(parseEventEnvelope(
      JSON.stringify({ ...envelope, type: 'something.else' }),
      'device.status.changed',
    )).toBeNull()
    expect(parseEventEnvelope(
      JSON.stringify(makeSentinelReportEnvelope()),
      'device.status.changed',
    )).toBeNull()
  })

  it('requires complete envelope metadata', () => {
    const envelope = makeDeviceStatusEnvelope()
    expect(parseEventEnvelope(JSON.stringify({ ...envelope, sequence: 'one' }), 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope(JSON.stringify({ ...envelope, eventId: 12 }), 'device.status.changed')).toBeNull()
    expect(parseEventEnvelope(JSON.stringify({ ...envelope, occurredAt: null }), 'device.status.changed')).toBeNull()
  })
})
