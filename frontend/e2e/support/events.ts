import type { Page } from '@playwright/test'

export interface EventSourceMockController {
  /** Number of EventSource instances constructed by the current page. */
  instanceCount: () => Promise<number>
  /** Number of instances that are not closed. */
  activeCount: () => Promise<number>
  /** URLs passed to the EventSource constructor in order. */
  urls: () => Promise<string[]>
  /** Registered listener count for one event type on the latest (or indexed) instance. */
  listenerCount: (type: string, index?: number) => Promise<number>
  /** Simulates the stream opening/reconnecting on the latest (or indexed) instance. */
  open: (index?: number) => Promise<void>
  /** Simulates an error event with the given native readyState (0 = reconnecting, 2 = closed). */
  fail: (readyState?: number, index?: number) => Promise<void>
  /** Emits a named SSE frame; object data is serialized as JSON and strings are sent raw. */
  emit: (type: string, data: unknown, lastEventId?: string, index?: number) => Promise<void>
  /** Closes the latest (or indexed) instance. */
  close: (index?: number) => Promise<void>
}

/**
 * Installs a controllable stand-in for the browser EventSource before page scripts run.
 * The default mock stays in CONNECTING without opening, so existing pages tests that do not
 * exercise live updates see no SSE traffic or console errors and their REST request counts
 * are unchanged.
 */
export async function installEventSourceMock(page: Page): Promise<void> {
  await page.addInitScript(() => {
    const host = window as unknown as {
      __netscopeEvents?: Record<string, (...args: unknown[]) => unknown>
    }
    if (host.__netscopeEvents) return

    const instances: MockEventSource[] = []
    const resolve = (index?: number) => instances[index ?? instances.length - 1]

    class MockEventSource {
      static readonly CONNECTING = 0
      static readonly OPEN = 1
      static readonly CLOSED = 2

      readonly CONNECTING = 0
      readonly OPEN = 1
      readonly CLOSED = 2
      readonly url: string
      readyState = 0
      closed = false
      onopen: ((event: Event) => unknown) | null = null
      onerror: ((event: Event) => unknown) | null = null
      onmessage: ((event: MessageEvent) => unknown) | null = null
      private readonly listeners = new Map<string, Set<EventListenerOrEventListenerObject>>()

      constructor(url: string | URL) {
        this.url = String(url)
        instances.push(this)
      }

      addEventListener(type: string, listener: EventListenerOrEventListenerObject | null) {
        if (!listener) return
        let set = this.listeners.get(type)
        if (!set) {
          set = new Set()
          this.listeners.set(type, set)
        }
        set.add(listener)
      }

      removeEventListener(type: string, listener: EventListenerOrEventListenerObject | null) {
        if (!listener) return
        this.listeners.get(type)?.delete(listener)
      }

      dispatchEvent(event: Event) {
        for (const listener of [...(this.listeners.get(event.type) ?? [])]) {
          if (typeof listener === 'function') listener.call(this, event)
          else listener.handleEvent(event)
        }
        const handler = event.type === 'open'
          ? this.onopen
          : event.type === 'error'
            ? this.onerror
            : event.type === 'message'
              ? this.onmessage
              : null
        if (handler) handler.call(this, event as never)
        return true
      }

      close() {
        this.closed = true
        this.readyState = 2
      }

      open() {
        if (this.closed || this.readyState === 2) return
        this.readyState = 1
        this.dispatchEvent(new Event('open'))
      }

      fail(readyState: number) {
        if (this.closed) return
        this.readyState = readyState
        this.dispatchEvent(new Event('error'))
      }

      emit(type: string, data: unknown, lastEventId = '1') {
        if (this.closed || this.readyState === 2) return
        const payload = typeof data === 'string' ? data : JSON.stringify(data)
        this.dispatchEvent(new MessageEvent(type, { data: payload, lastEventId }))
      }

      listenerCount(type?: string) {
        if (type !== undefined) return this.listeners.get(type)?.size ?? 0
        let total = 0
        for (const set of this.listeners.values()) total += set.size
        return total
      }
    }

    ;(window as unknown as { EventSource: typeof EventSource }).EventSource =
      MockEventSource as unknown as typeof EventSource
    host.__netscopeEvents = {
      instanceCount: () => instances.length,
      activeCount: () => instances.filter((source) => !source.closed && source.readyState !== 2).length,
      urls: () => instances.map((source) => source.url),
      listenerCount: (type: unknown, index: unknown) => {
        const source = resolve(typeof index === 'number' ? index : undefined)
        return source ? source.listenerCount(String(type)) : 0
      },
      open: (index: unknown) => {
        resolve(typeof index === 'number' ? index : undefined)?.open()
      },
      fail: (readyState: unknown, index: unknown) => {
        resolve(typeof index === 'number' ? index : undefined)?.fail(
          typeof readyState === 'number' ? readyState : 0,
        )
      },
      emit: (type: unknown, data: unknown, lastEventId: unknown, index: unknown) => {
        resolve(typeof index === 'number' ? index : undefined)?.emit(
          String(type),
          data,
          typeof lastEventId === 'string' ? lastEventId : '1',
        )
      },
      close: (index: unknown) => {
        resolve(typeof index === 'number' ? index : undefined)?.close()
      },
    }
  })
}

/** Returns typed controls for the EventSource mock installed in the current page. */
export function getEventSourceMock(page: Page): EventSourceMockController {
  async function call<T>(method: string, args: unknown[] = []): Promise<T> {
    return page.evaluate(({ method: name, args: methodArgs }) => {
      const controller = (window as unknown as {
        __netscopeEvents: Record<string, (...values: unknown[]) => unknown>
      }).__netscopeEvents
      return controller[name](...methodArgs) as T
    }, { method, args })
  }

  return {
    instanceCount: () => call<number>('instanceCount'),
    activeCount: () => call<number>('activeCount'),
    urls: () => call<string[]>('urls'),
    listenerCount: (type, index) => call<number>('listenerCount', [type, index]),
    open: async (index) => { await call('open', [index]) },
    fail: async (readyState = 0, index) => { await call('fail', [readyState, index]) },
    emit: async (type, data, lastEventId = '1', index) => {
      await call('emit', [type, data, lastEventId, index])
    },
    close: async (index) => { await call('close', [index]) },
  }
}
