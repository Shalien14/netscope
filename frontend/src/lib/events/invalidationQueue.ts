import type { QueryClient } from '@tanstack/react-query'
import { queryKeys } from '../api/queries'

export type EventInvalidationTarget = 'devices' | 'diagnostics' | 'reconnect' | 'resync'

/** Short bounded window that batches bursts of related SSE events into one REST refetch. */
export const EVENT_COALESCE_WINDOW_MS = 150

interface PendingInvalidation {
  devices: boolean
  diagnostics: boolean
  resync: boolean
}

/**
 * Coalesces event-driven query invalidations. The timer starts with the first event in a
 * batch and flushes once after the bounded window, so a continuous stream of events cannot
 * postpone refreshes indefinitely.
 */
export class EventInvalidationQueue {
  private pending: PendingInvalidation = { devices: false, diagnostics: false, resync: false }
  private timer: ReturnType<typeof setTimeout> | null = null
  private disposed = false

  constructor(
    private readonly queryClient: QueryClient,
    private readonly windowMs: number = EVENT_COALESCE_WINDOW_MS,
  ) {}

  schedule(target: EventInvalidationTarget): void {
    if (this.disposed) return
    if (target === 'resync') {
      this.pending.resync = true
    } else {
      if (target === 'devices' || target === 'reconnect') this.pending.devices = true
      if (target === 'diagnostics' || target === 'reconnect') this.pending.diagnostics = true
    }
    if (this.timer === null) {
      this.timer = setTimeout(() => {
        this.timer = null
        void this.flush()
      }, this.windowMs)
    }
  }

  /** Clears any pending batch without marking the queue unusable (used on effect cleanup). */
  cancel(): void {
    if (this.timer !== null) clearTimeout(this.timer)
    this.timer = null
    this.pending = { devices: false, diagnostics: false, resync: false }
  }

  dispose(): void {
    this.cancel()
    this.disposed = true
  }

  async flush(): Promise<void> {
    if (this.timer !== null) clearTimeout(this.timer)
    this.timer = null
    const pending = this.pending
    this.pending = { devices: false, diagnostics: false, resync: false }
    if (!pending.devices && !pending.diagnostics && !pending.resync) return

    if (pending.resync) {
      // A resync means the event cursor (and any event-derived state) cannot be trusted:
      // invalidate every cached query and let active queries refetch from authoritative REST.
      await this.queryClient.invalidateQueries({ refetchType: 'active' }, { cancelRefetch: false })
      return
    }

    const tasks: Array<Promise<void>> = []
    if (pending.devices) {
      tasks.push(this.queryClient.invalidateQueries(
        { queryKey: queryKeys.devices, refetchType: 'active' },
        { cancelRefetch: false },
      ))
    }
    if (pending.diagnostics) {
      // Latest report and history are mutable; immutable report detail queries are left alone.
      tasks.push(this.queryClient.invalidateQueries(
        { queryKey: queryKeys.diagnostics, exact: true, refetchType: 'active' },
        { cancelRefetch: false },
      ))
      tasks.push(this.queryClient.invalidateQueries(
        { queryKey: queryKeys.diagnosticHistoryRoot, refetchType: 'active' },
        { cancelRefetch: false },
      ))
    }
    await Promise.all(tasks)
  }
}
