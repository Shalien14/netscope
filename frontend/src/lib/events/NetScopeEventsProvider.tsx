import {
  createContext,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { apiBaseUrl } from '../api/client'
import { NETSCOPE_EVENT_NAMES, parseEventEnvelope } from './events'
import { EVENT_COALESCE_WINDOW_MS, EventInvalidationQueue } from './invalidationQueue'

const EVENT_SOURCE_CONNECTING = 0
const EVENT_SOURCE_OPEN = 1
const EVENT_SOURCE_CLOSED = 2

export type NetScopeEventConnectionState =
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  | 'disconnected'

export interface NetScopeEventsContextValue {
  connectionState: NetScopeEventConnectionState
  streamUrl: string
}

const defaultContextValue: NetScopeEventsContextValue = {
  connectionState: 'disconnected',
  streamUrl: `${apiBaseUrl}/events`,
}

const NetScopeEventsContext = createContext<NetScopeEventsContextValue | null>(null)

export interface NetScopeEventsProviderProps {
  children: ReactNode
  /** Bounded coalescing window for event-driven query invalidations. */
  coalesceMs?: number
}

/**
 * Owns the single shared browser EventSource for the mounted dashboard.
 *
 * Native EventSource handles automatic reconnection after transient network failures; this
 * provider never opens manual retry loops. It only observes the CONNECTING/OPEN/CLOSED state
 * for the UI indicator, parses versioned envelopes defensively, and coalesces query
 * invalidations for the active TanStack Query client. REST polling remains the fallback when
 * the stream is unavailable (for example in remote mode where the endpoint is disabled).
 */
export function NetScopeEventsProvider({
  children,
  coalesceMs = EVENT_COALESCE_WINDOW_MS,
}: NetScopeEventsProviderProps) {
  const queryClient = useQueryClient()
  const [connectionState, setConnectionState] = useState<NetScopeEventConnectionState>('connecting')
  const streamUrl = `${apiBaseUrl}/events`
  const queue = useMemo(
    () => new EventInvalidationQueue(queryClient, coalesceMs),
    [queryClient, coalesceMs],
  )

  useEffect(() => {
    if (typeof EventSource === 'undefined') {
      setConnectionState('disconnected')
      return
    }

    let source: EventSource
    try {
      source = new EventSource(streamUrl)
    } catch {
      setConnectionState('disconnected')
      return
    }

    setConnectionState('connecting')

    const handleOpen = () => {
      setConnectionState('connected')
      // Initial open and every native EventSource reconnect recover anything missed while
      // the stream was not open. coalesceMs batches this with any replay frames.
      queue.schedule('reconnect')
    }

    const handleError = () => {
      if (source.readyState === EVENT_SOURCE_CLOSED) {
        setConnectionState('disconnected')
      } else if (source.readyState === EVENT_SOURCE_CONNECTING) {
        setConnectionState('reconnecting')
      } else if (source.readyState === EVENT_SOURCE_OPEN) {
        setConnectionState('connected')
      }
    }

    const handlers: Array<[string, (event: Event) => void]> = NETSCOPE_EVENT_NAMES.map((name) => {
      const handler = (event: Event) => {
        const data = (event as MessageEvent<unknown>).data
        const envelope = parseEventEnvelope(data, name)
        if (!envelope) return
        if (name === 'device.status.changed') {
          queue.schedule('devices')
        } else if (name === 'sentinel.report.published') {
          queue.schedule('diagnostics')
        } else {
          queue.schedule('resync')
        }
      }
      return [name, handler]
    })

    source.addEventListener('open', handleOpen)
    source.addEventListener('error', handleError)
    for (const [name, handler] of handlers) {
      source.addEventListener(name, handler)
    }

    return () => {
      source.removeEventListener('open', handleOpen)
      source.removeEventListener('error', handleError)
      for (const [name, handler] of handlers) {
        source.removeEventListener(name, handler)
      }
      source.close()
      queue.cancel()
    }
  }, [queue, streamUrl])

  const value = useMemo<NetScopeEventsContextValue>(
    () => ({ connectionState, streamUrl }),
    [connectionState, streamUrl],
  )

  return (
    <NetScopeEventsContext.Provider value={value}>
      {children}
    </NetScopeEventsContext.Provider>
  )
}

/** Reads the shared live-stream state; safe to call from tests/layouts rendered without the provider. */
export function useNetScopeEvents(): NetScopeEventsContextValue {
  return useContext(NetScopeEventsContext) ?? defaultContextValue
}
