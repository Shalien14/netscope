import { expect, test, type Page } from '@playwright/test'
import { installApiMock } from './support/api'
import { getEventSourceMock } from './support/events'
import { expectNoAxeViolations } from './support/axe'
import { expectNoHorizontalOverflow, trackRuntimeErrors } from './support/helpers'

let sequence = 0

function envelope(type: string, payload: unknown) {
  sequence += 1
  return {
    version: 1,
    type,
    sequence,
    eventId: `00000000-0000-4000-8000-${String(sequence).padStart(12, '0')}`,
    occurredAt: new Date().toISOString(),
    payload,
  }
}

function liveStatus(page: Page) {
  return page.locator('.realtime-status')
}

async function expectLiveState(
  page: Page,
  state: 'connecting' | 'connected' | 'reconnecting' | 'disconnected',
  label: string,
) {
  await expect(liveStatus(page)).toHaveAttribute('data-realtime-state', state)
  await expect(liveStatus(page)).toHaveAttribute('title', `Live updates: ${label}`)
  await expect(page.getByRole('status', { name: `Live updates: ${label}`, exact: true })).toBeVisible()
}

test.describe('live dashboard updates over SSE', () => {
  test('a device.status.changed event updates the device inventory without a reload', async ({ page }) => {
    const api = await installApiMock(page)
    const events = getEventSourceMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()
    await expectLiveState(page, 'connecting', 'Connecting')

    expect(await events.instanceCount()).toBe(1)
    expect(await events.activeCount()).toBe(1)
    expect(await events.urls()).toEqual(['/api/v1/events'])
    expect(await events.listenerCount('open')).toBe(1)
    expect(await events.listenerCount('error')).toBe(1)
    expect(await events.listenerCount('device.status.changed')).toBe(1)
    expect(await events.listenerCount('sentinel.report.published')).toBe(1)
    expect(await events.listenerCount('resync.required')).toBe(1)

    await page.evaluate(() => {
      ;(window as unknown as { __netscopeMarker?: string }).__netscopeMarker = 'still-here'
    })

    await events.open()
    await expectLiveState(page, 'connected', 'Connected')
    await expect.poll(() => api.count('devices')).toBe(2)
    const devicesAfterConnect = api.count('devices')
    await expectNoAxeViolations(page, 'connected live status', { include: ['header.topbar'] })

    // The authoritative REST response changes while malformed/unknown frames are ignored.
    api.data.devices = api.data.devices.map((device) => (
      device.hostname === 'work-laptop' ? { ...device, monitoringStatus: 'OFFLINE' } : device
    ))
    const changed = envelope('device.status.changed', {
      deviceId: '11111111-1111-4111-8111-111111111111',
      previousStatus: 'ONLINE',
      currentStatus: 'OFFLINE',
      consecutiveFailures: 3,
      evaluatedAt: new Date().toISOString(),
    })
    await events.emit('device.status.changed', '{not-json')
    await events.emit('device.status.changed', { ...changed, version: 2 })
    await events.emit('device.status.changed', { ...changed, payload: 'invalid' })
    await events.emit('some.unknown.event', envelope('some.unknown.event', { ignored: true }))
    await events.emit('device.status.changed', changed)
    await events.emit('device.status.changed', changed)
    await events.emit('device.status.changed', changed)

    const row = page.locator('tr', { hasText: 'work-laptop' })
    await expect(row).toContainText('OFFLINE')
    await expect.poll(() => api.count('devices')).toBe(devicesAfterConnect + 1)
    await page.waitForTimeout(300)
    expect(api.count('devices')).toBe(devicesAfterConnect + 1)

    expect(await page.evaluate(() => (
      window as unknown as { __netscopeMarker?: string }
    ).__netscopeMarker)).toBe('still-here')
    await expect(page).toHaveURL(/\/devices$/)
    expect(await events.instanceCount()).toBe(1)
    expect(await events.activeCount()).toBe(1)
    await expectNoHorizontalOverflow(page, 'devices after live update')
    expect(runtime.errors).toEqual([])
  })

  test('a sentinel.report.published event refreshes latest report and history without refetching detail', async ({ page }) => {
    const api = await installApiMock(page)
    const events = getEventSourceMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/sentinel')
    await expect(page.getByText('SENTINEL DIAGNOSTICS · REPORT #31')).toBeVisible()
    await events.open()
    await expectLiveState(page, 'connected', 'Connected')
    await expect.poll(() => api.count('diagnostics')).toBe(2)
    await expect.poll(() => api.count('diagnosticHistory')).toBe(2)
    const diagnosticsBaseline = api.count('diagnostics')
    const historyBaseline = api.count('diagnosticHistory')

    const newReport = {
      ...api.data.diagnostics,
      reportId: 32,
      reportTimestamp: new Date().toISOString(),
      summary: 'Sentinel live report summary.',
      findingCount: 1,
      findings: api.data.diagnostics.findings.slice(0, 1),
    }
    api.data.diagnostics = newReport
    api.data.diagnosticHistory = {
      ...api.data.diagnosticHistory,
      count: api.data.diagnosticHistory.count + 1,
      reports: [newReport, ...api.data.diagnosticHistory.reports],
    }
    const published = envelope('sentinel.report.published', { reportId: 32, findingCount: 1 })
    await events.emit('sentinel.report.published', published)
    await events.emit('sentinel.report.published', published)

    await expect(page.getByText('SENTINEL DIAGNOSTICS · REPORT #32')).toBeVisible()
    await expect(page.getByText('Sentinel live report summary.').first()).toBeVisible()
    await expect(page.getByRole('link', { name: /Report #32/ }).first()).toBeVisible()
    await expect.poll(() => api.count('diagnostics')).toBe(diagnosticsBaseline + 1)
    await expect.poll(() => api.count('diagnosticHistory')).toBe(historyBaseline + 1)
    await page.waitForTimeout(300)
    expect(api.count('diagnostics')).toBe(diagnosticsBaseline + 1)
    expect(api.count('diagnosticHistory')).toBe(historyBaseline + 1)
    expect(api.requests.filter((request) => request.name === 'diagnosticHistory').at(-1)?.search).toBe('?limit=20')

    // SPA navigation keeps the single shared stream; immutable detail is not invalidated.
    await page.getByRole('link', { name: 'Open report details' }).click()
    await expect(page).toHaveURL(/\/sentinel\/32$/)
    await expect(page.getByRole('heading', { level: 2, name: 'Report #32', exact: true })).toBeVisible()
    expect(api.count('diagnosticDetail')).toBe(1)
    expect(await events.instanceCount()).toBe(1)
    expect(await events.activeCount()).toBe(1)

    await events.emit('sentinel.report.published', envelope('sentinel.report.published', { reportId: 33, findingCount: 0 }))
    await page.waitForTimeout(300)
    expect(api.count('diagnosticDetail')).toBe(1)
    expect(api.count('diagnostics')).toBe(diagnosticsBaseline + 1)
    expect(await events.instanceCount()).toBe(1)

    await expectNoHorizontalOverflow(page, 'sentinel detail after live update')
    expect(runtime.errors).toEqual([])
  })

  test('connection loss shows status and native reconnection restores missed data', async ({ page }) => {
    const api = await installApiMock(page)
    const events = getEventSourceMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()
    await events.open()
    await expectLiveState(page, 'connected', 'Connected')
    await expect.poll(() => api.count('devices')).toBe(2)
    const baseline = api.count('devices')

    // Transient server loss: native EventSource stays CONNECTING and retries by itself.
    await events.fail(0)
    await expectLiveState(page, 'reconnecting', 'Reconnecting')
    await expectNoAxeViolations(page, 'reconnecting live status', { include: ['header.topbar'] })

    api.data.devices = api.data.devices.map((device) => (
      device.hostname === 'work-laptop' ? { ...device, monitoringStatus: 'SUSPECTED_OFFLINE' } : device
    ))
    await page.waitForTimeout(300)
    expect(api.count('devices')).toBe(baseline)

    // Native reconnection fires open on the same EventSource; missed changes are recovered.
    await events.open()
    await expectLiveState(page, 'connected', 'Connected')
    await expect.poll(() => api.count('devices')).toBe(baseline + 1)
    await expect(page.locator('tr', { hasText: 'work-laptop' })).toContainText('SUSPECTED OFFLINE')
    expect(await events.instanceCount()).toBe(1)

    // A fatal close reports Disconnected without disturbing REST API connectivity.
    await events.fail(2)
    await expectLiveState(page, 'disconnected', 'Disconnected')
    await expectNoAxeViolations(page, 'disconnected live status', { include: ['header.topbar'] })
    await expect(page.locator('.api-status')).toContainText('API connected')
    await expect(page.locator('tr', { hasText: 'work-laptop' })).toContainText('SUSPECTED OFFLINE')
    await page.waitForTimeout(300)
    expect(api.count('devices')).toBe(baseline + 1)
    await expectNoHorizontalOverflow(page, 'devices after connection loss')
    expect(runtime.errors).toEqual([])
  })

  test('resync.required refreshes every authoritative resource shown on the overview', async ({ page }) => {
    const api = await installApiMock(page)
    const events = getEventSourceMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    await events.open()
    await expectLiveState(page, 'connected', 'Connected')
    await expect.poll(() => api.count('devices')).toBe(2)
    await expect.poll(() => api.count('diagnostics')).toBe(2)
    await expect.poll(() => api.count('diagnosticHistory')).toBe(2)
    const healthRequestsBeforeResync = api.count('health')
    expect(healthRequestsBeforeResync).toBeGreaterThanOrEqual(1)
    expect(api.count('healthHistory')).toBe(1)

    const newHealth = {
      ...api.data.health,
      snapshotId: 15,
      snapshotTimestamp: new Date().toISOString(),
      assessedAt: new Date().toISOString(),
      overallStatus: 'HEALTHY',
      networkQuality: 'GOOD',
      externalConnectivityStatus: 'HEALTHY',
      qualityFindings: [],
      assessmentExplanation: 'Network health is within expected ranges after resync.',
    }
    api.data.health = newHealth
    api.data.healthHistory = {
      ...api.data.healthHistory,
      snapshots: [newHealth, ...api.data.healthHistory.snapshots.slice(1)],
    }
    api.data.devices = api.data.devices.map((device) => (
      device.hostname === 'work-laptop' ? { ...device, monitoringStatus: 'OFFLINE' } : device
    ))
    const newReport = {
      ...api.data.diagnostics,
      reportId: 32,
      reportTimestamp: new Date().toISOString(),
      summary: 'Resynced report summary.',
      findingCount: 0,
      findings: [],
    }
    api.data.diagnostics = newReport
    api.data.diagnosticHistory = {
      ...api.data.diagnosticHistory,
      count: api.data.diagnosticHistory.count + 1,
      reports: [newReport, ...api.data.diagnosticHistory.reports],
    }

    await events.emit('resync.required', envelope('resync.required', {
      reason: 'REPLAY_UNAVAILABLE',
      requestedLastEventId: 1,
      oldestRetainedSequence: 10,
      latestSequence: 20,
    }))

    await expect(page.getByRole('heading', {
      level: 2,
      name: 'Network health is within expected ranges after resync.',
    })).toBeVisible()
    await expect(page.getByText('Snapshot #15')).toBeVisible()
    await expect(page.getByText('REPORT #32', { exact: true })).toBeVisible()
    await expect(page.getByText('Resynced report summary.').first()).toBeVisible()

    await expect.poll(() => api.count('devices')).toBe(3)
    await expect.poll(() => api.count('health')).toBeGreaterThan(healthRequestsBeforeResync)
    await expect.poll(() => api.count('healthHistory')).toBe(2)
    await expect.poll(() => api.count('diagnostics')).toBe(3)
    await expect.poll(() => api.count('diagnosticHistory')).toBe(3)
    await expect.poll(() => api.count('system')).toBeGreaterThanOrEqual(2)
    await expect.poll(() => api.count('interfaces')).toBeGreaterThanOrEqual(2)
    await expect.poll(() => api.count('gateway')).toBeGreaterThanOrEqual(2)
    await expect.poll(() => api.count('subnet')).toBeGreaterThanOrEqual(2)

    expect(await events.instanceCount()).toBe(1)
    expect(await events.activeCount()).toBe(1)
    await expectNoHorizontalOverflow(page, 'overview after resync')
    expect(runtime.errors).toEqual([])
  })
})
