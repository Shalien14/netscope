import { act, cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SnapshotFreshness } from './SnapshotFreshness'

const NOW = Date.parse('2026-12-01T10:24:00Z')
const SNAPSHOT = '2026-12-01T10:22:00Z'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('SnapshotFreshness', () => {
  it('keeps the displayed age calm and only re-renders at the next label boundary', () => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW)
    const clock = vi.fn(() => Date.now())

    render(<SnapshotFreshness timestamp={SNAPSHOT} clock={clock} />)

    expect(screen.getByText('2m old')).toBeInTheDocument()
    const callsAfterMount = clock.mock.calls.length

    // Nothing changes between 2m and 3m old, so no timer fires and no re-render occurs.
    act(() => {
      vi.advanceTimersByTime(59_999)
    })
    expect(screen.getByText('2m old')).toBeInTheDocument()
    expect(clock.mock.calls.length).toBe(callsAfterMount)

    act(() => {
      vi.advanceTimersByTime(1)
    })
    expect(screen.getByText('3m old')).toBeInTheDocument()
    expect(clock.mock.calls.length).toBeGreaterThan(callsAfterMount)
    expect(screen.queryByText('Stale')).not.toBeInTheDocument()
  })

  it('updates the age label every second during the first minute and at 10 seconds', () => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW)
    const freshTimestamp = new Date(NOW - 3_000).toISOString()

    render(<SnapshotFreshness timestamp={freshTimestamp} />)
    expect(screen.getByText('just now')).toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(6_999)
    })
    expect(screen.getByText('just now')).toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(1)
    })
    expect(screen.getByText('10s old')).toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(1_000)
    })
    expect(screen.getByText('11s old')).toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(49_000)
    })
    expect(screen.getByText('1m old')).toBeInTheDocument()
  })

  it('shows the stale warning only after the five-minute threshold is exceeded', () => {
    vi.useFakeTimers()
    // Exactly five minutes after the snapshot: not stale yet (threshold is strict).
    vi.setSystemTime(Date.parse('2026-12-01T10:27:00Z'))

    render(<SnapshotFreshness timestamp={SNAPSHOT} />)

    expect(screen.getByText('5m old')).toBeInTheDocument()
    expect(screen.queryByText('Stale')).not.toBeInTheDocument()
    expect(screen.queryByText(/more than 5 minutes old/i)).not.toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(1_000)
    })

    expect(screen.getByText('Stale')).toBeInTheDocument()
    expect(screen.getByText(/more than 5 minutes old/i)).toBeInTheDocument()
    expect(screen.getByText(/newer health data may not exist until the service restarts/i)).toBeInTheDocument()
    expect(screen.getByText(/Device presence is monitored separately about every 30 seconds/i)).toBeInTheDocument()
    expect(screen.getByText('5m old')).toBeInTheDocument()
  })

  it('honours a configurable staleness threshold and reports it in the warning', () => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW) // snapshot is exactly 2 minutes old

    render(<SnapshotFreshness timestamp={SNAPSHOT} staleAfterMs={120_000} />)
    expect(screen.queryByText('Stale')).not.toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(1_000)
    })

    expect(screen.getByText('Stale')).toBeInTheDocument()
    expect(screen.getByText(/more than 2 minutes old \(stale threshold: 2 minutes\)/i)).toBeInTheDocument()
  })

  it('cleans up its timer on unmount', () => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW)
    const clock = vi.fn(() => Date.now())

    const { unmount } = render(<SnapshotFreshness timestamp={SNAPSHOT} clock={clock} />)
    expect(vi.getTimerCount()).toBe(1)

    unmount()
    expect(vi.getTimerCount()).toBe(0)

    const callsAfterUnmount = clock.mock.calls.length
    act(() => {
      vi.advanceTimersByTime(10 * 60_000)
    })
    expect(clock.mock.calls.length).toBe(callsAfterUnmount)
  })

  it('shows the recorded timestamp and handles missing or invalid timestamps without timers', () => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW)

    const { rerender } = render(<SnapshotFreshness timestamp={SNAPSHOT} assessedAt="2026-12-01T10:22:05Z" />)
    const recorded = document.querySelector(`time[datetime="${SNAPSHOT}"]`)
    expect(recorded).not.toBeNull()
    expect(recorded?.textContent).not.toBe('Unavailable')
    expect(screen.getByText(/Assessed/)).toBeInTheDocument()

    rerender(<SnapshotFreshness timestamp="not-a-date" />)
    expect(screen.getAllByText('Unavailable').length).toBeGreaterThanOrEqual(2)
    expect(vi.getTimerCount()).toBe(0)

    rerender(<SnapshotFreshness timestamp={undefined} />)
    expect(vi.getTimerCount()).toBe(0)
    expect(screen.queryByText('Stale')).not.toBeInTheDocument()
  })
})
