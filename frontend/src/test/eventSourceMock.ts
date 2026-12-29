import { vi } from 'vitest'

type MockListener = EventListenerOrEventListenerObject

/**
 * Controllable stand-in for the browser EventSource API. It records listener
 * registration, connection state transitions, and dispatched frames without
 * opening a network connection.
 */
export class MockEventSource {
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSED = 2
  static instances: MockEventSource[] = []

  readonly CONNECTING = 0
  readonly OPEN = 1
  readonly CLOSED = 2
  readonly url: string
  readyState = 0
  closed = false
  onopen: ((this: EventSource, ev: Event) => unknown) | null = null
  onerror: ((this: EventSource, ev: Event) => unknown) | null = null
  onmessage: ((this: EventSource, ev: MessageEvent) => unknown) | null = null

  private readonly listeners = new Map<string, Set<MockListener>>()

  constructor(url: string | URL) {
    this.url = String(url)
    MockEventSource.instances.push(this)
  }

  addEventListener(type: string, listener: MockListener | null): void {
    if (!listener) return
    let set = this.listeners.get(type)
    if (!set) {
      set = new Set()
      this.listeners.set(type, set)
    }
    set.add(listener)
  }

  removeEventListener(type: string, listener: MockListener | null): void {
    if (!listener) return
    this.listeners.get(type)?.delete(listener)
  }

  dispatchEvent(event: Event): boolean {
    const listeners = [...(this.listeners.get(event.type) ?? [])]
    for (const listener of listeners) {
      if (typeof listener === 'function') listener.call(this, event)
      else listener.handleEvent(event)
    }
    const property = `on${event.type}` as 'onopen' | 'onerror' | 'onmessage'
    const handler = this[property]
    if (typeof handler === 'function') handler.call(this as unknown as EventSource, event as never)
    return true
  }

  close(): void {
    this.closed = true
    this.readyState = this.CLOSED
  }

  /** Simulates the stream opening (initial connect or native reconnection). */
  open(): void {
    if (this.closed || this.readyState === this.CLOSED) return
    this.readyState = this.OPEN
    this.dispatchEvent(new Event('open'))
  }

  /** Simulates an error event with the readyState the native EventSource would expose. */
  fail(readyState: number = this.CONNECTING): void {
    if (this.closed) return
    this.readyState = readyState
    this.dispatchEvent(new Event('error'))
  }

  /** Simulates a named SSE frame. Object data is serialized as the versioned JSON envelope. */
  emit(type: string, data: unknown, lastEventId = '1'): void {
    if (this.closed || this.readyState === this.CLOSED) return
    const payload = typeof data === 'string' ? data : JSON.stringify(data)
    this.dispatchEvent(new MessageEvent(type, { data: payload, lastEventId }))
  }

  listenerCount(type?: string): number {
    if (type !== undefined) return this.listeners.get(type)?.size ?? 0
    let total = 0
    for (const set of this.listeners.values()) total += set.size
    return total
  }

  static reset(): void {
    MockEventSource.instances = []
  }

  static install(): void {
    MockEventSource.reset()
    vi.stubGlobal('EventSource', MockEventSource)
  }
}
