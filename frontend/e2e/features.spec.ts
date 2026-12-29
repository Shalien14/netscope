import { expect, test, type Page } from '@playwright/test'
import {
  buildApiData,
  installApiMock,
  notFoundOn,
  type MockResponse,
} from './support/api'
import { expectNoHorizontalOverflow, trackRuntimeErrors } from './support/helpers'

const isDesktop = () => test.info().project.name === 'desktop'

async function openNavTarget(page: Page, label: string) {
  if (isDesktop()) {
    await page.getByRole('link', { name: label, exact: true }).click()
  } else {
    await page.getByRole('button', { name: 'Open navigation menu' }).click()
    const dialog = page.getByRole('dialog', { name: 'Navigation menu' })
    await dialog.getByRole('link', { name: label, exact: true }).click()
    await expect(dialog).toBeHidden()
  }
}

test.describe('History limit selector and URL state', () => {
  test('limit selection is reflected in the URL, API requests, summaries, and shared URLs', async ({ page }) => {
    const api = await installApiMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/history')
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    await expect(page.getByText('Report #31').first()).toBeVisible()

    const limitSelect = page.getByLabel('Records per endpoint')
    await expect(limitSelect).toHaveValue('20')
    await expect(page).not.toHaveURL(/limit=|tab=/)
    await expect(page.getByText(/does not support date-range filters or arbitrary pagination/i)).toBeVisible()
    await expect(page.getByText(/Fewer records exist than the selected limit of 20/i)).toBeVisible()
    await expect(page.getByText(/Returned 3 of up to 20 health snapshots and 3 of up to 20 diagnostic reports/i)).toBeVisible()

    expect(api.count('healthHistory')).toBe(1)
    expect(api.count('diagnosticHistory')).toBe(1)
    expect(api.requests.filter((r) => r.name === 'healthHistory').map((r) => r.search)).toEqual(['?limit=20'])
    expect(api.requests.filter((r) => r.name === 'diagnosticHistory').map((r) => r.search)).toEqual(['?limit=20'])

    await limitSelect.selectOption('50')
    await expect(page).toHaveURL(/\/history\?limit=50$/)
    await expect(limitSelect).toHaveValue('50')
    await expect(page.getByText(/50 health snapshots and 50 diagnostic reports/i)).toBeVisible()
    await expect(page.getByText(/Fewer records exist than the selected limit of 50/i)).toBeVisible()
    await expect.poll(() => api.count('healthHistory')).toBe(2)
    await expect.poll(() => api.count('diagnosticHistory')).toBe(2)
    expect(api.requests.filter((r) => r.name === 'healthHistory').at(-1)?.search).toBe('?limit=50')
    expect(api.requests.filter((r) => r.name === 'diagnosticHistory').at(-1)?.search).toBe('?limit=50')

    // A reloaded/shared URL restores the same limit and tab.
    await page.goto('/history?limit=10&tab=diagnostics')
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByLabel('Records per endpoint')).toHaveValue('10')
    await expect(page.getByText('Report #31').first()).toBeVisible()
    await expect(page.getByText('Snapshot #14')).toHaveCount(0)
    await expect(page.getByText(/Fewer diagnostic reports exist than the selected limit of 10/i)).toBeVisible()
    await expect.poll(() => api.requests.filter((r) => r.name === 'healthHistory').at(-1)?.search).toBe('?limit=10')
    await expect.poll(() => api.requests.filter((r) => r.name === 'diagnosticHistory').at(-1)?.search).toBe('?limit=10')

    await expectNoHorizontalOverflow(page, 'history shared URL')
    expect(runtime.errors).toEqual([])
  })

  test('switching tabs never triggers duplicate requests and back/forward restores tab and limit', async ({ page }) => {
    const api = await installApiMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/history')
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    await expect(page.getByText('Report #31').first()).toBeVisible()
    expect(api.count('healthHistory')).toBe(1)
    expect(api.count('diagnosticHistory')).toBe(1)

    await page.getByRole('tab', { name: 'Health history' }).click()
    await expect(page).toHaveURL(/\/history\?tab=health$/)
    await expect(page.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    await expect(page.getByText('DIAGNOSTIC REPORT', { exact: true })).toHaveCount(0)
    expect(api.count('healthHistory')).toBe(1)
    expect(api.count('diagnosticHistory')).toBe(1)

    await page.getByRole('tab', { name: 'Diagnostic history' }).click()
    await expect(page).toHaveURL(/\/history\?tab=diagnostics$/)
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByText('DIAGNOSTIC REPORT', { exact: true }).first()).toBeVisible()
    await expect(page.getByText('HEALTH SNAPSHOT', { exact: true })).toHaveCount(0)
    expect(api.count('healthHistory')).toBe(1)
    expect(api.count('diagnosticHistory')).toBe(1)

    // Combine with a limit change.
    await page.getByLabel('Records per endpoint').selectOption('10')
    await expect(page).toHaveURL(/\/history\?tab=diagnostics&limit=10$/)
    await expect.poll(() => api.count('healthHistory')).toBe(2)
    await expect.poll(() => api.count('diagnosticHistory')).toBe(2)
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')

    // Back to the previous limit: cached limit=20 data is reused, no new requests.
    await page.goBack()
    await expect(page).toHaveURL(/\/history\?tab=diagnostics$/)
    await expect(page.getByLabel('Records per endpoint')).toHaveValue('20')
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')
    await page.waitForTimeout(150)
    expect(api.count('healthHistory')).toBe(2)
    expect(api.count('diagnosticHistory')).toBe(2)

    await page.goBack()
    await expect(page).toHaveURL(/\/history\?tab=health$/)
    await expect(page.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByText('HEALTH SNAPSHOT', { exact: true }).first()).toBeVisible()
    expect(api.count('healthHistory')).toBe(2)
    expect(api.count('diagnosticHistory')).toBe(2)

    await page.goBack()
    await expect(page).not.toHaveURL(/tab=|limit=/)
    await expect(page.getByRole('tab', { name: 'All history' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    await expect(page.getByText('Report #31').first()).toBeVisible()
    expect(api.count('healthHistory')).toBe(2)
    expect(api.count('diagnosticHistory')).toBe(2)

    await page.goForward()
    await expect(page).toHaveURL(/\/history\?tab=health$/)
    await expect(page.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    expect(api.count('healthHistory')).toBe(2)
    expect(api.count('diagnosticHistory')).toBe(2)

    // Keyboard support: roving tab focus with arrow keys, Home, and End.
    await page.getByRole('tab', { name: 'Health history' }).focus()
    await page.keyboard.press('ArrowRight')
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toBeFocused()
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')
    await expect(page).toHaveURL(/\/history\?tab=diagnostics$/)
    await page.keyboard.press('Home')
    await expect(page.getByRole('tab', { name: 'All history' })).toBeFocused()
    await expect(page.getByRole('tab', { name: 'All history' })).toHaveAttribute('aria-selected', 'true')
    await page.keyboard.press('ArrowLeft')
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toBeFocused()
    // Every tab switch and history traversal reused the cached responses for limit=20 and limit=10.
    expect(api.count('healthHistory')).toBe(2)
    expect(api.count('diagnosticHistory')).toBe(2)
    expect(runtime.errors).toEqual([])
  })

  test('clamps invalid limits, preserves non-preset valid limits, and shows empty states', async ({ page }) => {
    const api = await installApiMock(page)

    await page.goto('/history?limit=999&tab=nonsense')
    await expect(page.getByLabel('Records per endpoint')).toHaveValue('100')
    await expect(page.getByRole('tab', { name: 'All history' })).toHaveAttribute('aria-selected', 'true')
    await expect.poll(() => api.requests.filter((r) => r.name === 'healthHistory').at(-1)?.search).toBe('?limit=100')

    await page.goto('/history?limit=37&tab=health')
    const select = page.getByLabel('Records per endpoint')
    await expect(select).toHaveValue('37')
    await expect(select.locator('option')).toHaveText(['10 per endpoint', '20 per endpoint (default)', '37 per endpoint', '50 per endpoint', '100 per endpoint'])
    await expect(page.getByRole('tab', { name: 'Health history' })).toHaveAttribute('aria-selected', 'true')
    await expect.poll(() => api.requests.filter((r) => r.name === 'healthHistory').at(-1)?.search).toBe('?limit=37')

    await page.goto('/history?limit=-20')
    await expect(page.getByLabel('Records per endpoint')).toHaveValue('1')
    await expect.poll(() => api.requests.filter((r) => r.name === 'diagnosticHistory').at(-1)?.search).toBe('?limit=1')
  })

  test('shows explicit empty states for each tab when no history is persisted', async ({ page }) => {
    const empty = (kind: 'healthHistory' | 'diagnosticHistory'): MockResponse => ({
      kind: 'json',
      body: kind === 'healthHistory'
        ? { limit: 20, count: 0, snapshots: [] }
        : { limit: 20, count: 0, reports: [] },
    })
    await installApiMock(page, { overrides: { healthHistory: empty('healthHistory'), diagnosticHistory: empty('diagnosticHistory') } })

    await page.goto('/history')
    await expect(page.getByText('No history yet')).toBeVisible()
    await page.getByRole('tab', { name: 'Health history' }).click()
    await expect(page.getByText('No health snapshots yet')).toBeVisible()
    await page.getByRole('tab', { name: 'Diagnostic history' }).click()
    await expect(page.getByText('No diagnostic reports yet')).toBeVisible()
    await expect(page.getByText(/Returned 0 of up to 20/i)).toBeVisible()
  })
})

test.describe('Health snapshot freshness and accessible chart alternatives', () => {
  test('updates snapshot age and stale warning on a timer without refetching health data', async ({ page }) => {
    const FIXED_NOW = Date.parse('2026-12-01T10:24:00Z')
    const data = buildApiData(FIXED_NOW)
    await page.clock.install({ time: FIXED_NOW })
    const api = await installApiMock(page, { data })

    await page.goto('/health')
    await expect(page.getByText('2m old')).toBeVisible()
    await expect(page.getByRole('img', { name: 'Latency history across 3 snapshots' })).toBeVisible()
    await expect(page.getByText('Stale', { exact: true })).toHaveCount(0)

    // Pause a little after load so we can step to the exact 5 minute boundary.
    await page.clock.pauseAt(new Date(FIXED_NOW + 30_000))
    await expect(page.getByText('2m old')).toBeVisible()

    // 2m30s -> 5m00s: the age updates, but the snapshot is not stale at exactly 5 minutes.
    await page.clock.runFor(150_000)
    await expect(page.getByText('5m old')).toBeVisible()
    await expect(page.getByText('Stale', { exact: true })).toHaveCount(0)
    await expect(page.getByText(/more than 5 minutes old/i)).toHaveCount(0)

    // 5m00s -> 5m01s: the stale warning and its explanation appear, including the
    // distinction from the ~30s device monitoring cadence.
    await page.clock.runFor(1_000)
    await expect(page.getByText('Stale', { exact: true })).toBeVisible()
    await expect(page.getByText(/more than 5 minutes old/i)).toBeVisible()
    await expect(page.getByText(/newer health data may not exist until the service restarts/i)).toBeVisible()
    await expect(page.getByText(/Device presence is monitored separately about every 30 seconds/i)).toBeVisible()
    await expect(page.getByText('5m old')).toBeVisible()

    // Only the latest health snapshot and history were fetched once each; the age
    // updates came purely from the client-side timer. (The lightweight system
    // status poll may continue independently.)
    expect(api.requests.filter((r) => r.name === 'health')).toHaveLength(1)
    expect(api.requests.filter((r) => r.name === 'healthHistory')).toHaveLength(1)
    await expectNoHorizontalOverflow(page, 'health page with stale warning')
  })

  test('already-stale snapshots show the warning immediately with the recorded timestamp', async ({ page }) => {
    // buildApiData stamps the latest snapshot 2 minutes before its base time.
    const data = buildApiData(Date.now() - 18 * 60_000)
    await installApiMock(page, { data })
    const runtime = trackRuntimeErrors(page)

    await page.goto('/health')
    await expect(page.getByText('20m old')).toBeVisible()
    await expect(page.getByText('Stale', { exact: true })).toBeVisible()
    await expect(page.getByText(/more than 5 minutes old/i)).toBeVisible()
    await expect(page.getByText(/about every 30 seconds/i).last()).toBeVisible()
    const recorded = page.locator('.snapshot-age-row time')
    await expect(recorded).toHaveAttribute('datetime', data.health.snapshotTimestamp)
    await expect(recorded).not.toHaveText('')
    expect(runtime.errors).toEqual([])
  })

  test('charts have accessible names and descriptions, and data tables list timestamps and actual values', async ({ page }) => {
    const data = buildApiData()
    await installApiMock(page, { data })
    const runtime = trackRuntimeErrors(page)

    await page.goto('/health')
    const latencyChart = page.getByRole('img', { name: 'Latency history across 3 snapshots' })
    const lossChart = page.getByRole('img', { name: 'Packet-loss history across 3 snapshots' })
    await expect(latencyChart).toBeVisible()
    await expect(lossChart).toBeVisible()
    await expect(latencyChart.locator('svg.recharts-surface').first()).toBeVisible()
    await expect(lossChart.locator('svg.recharts-surface').first()).toBeVisible()

    const describedBy = await latencyChart.getAttribute('aria-describedby')
    expect(describedBy).toBe('latency-chart-description')
    await expect(page.locator('#latency-chart-description')).toHaveText(/Line chart of average latency in milliseconds/i)
    await expect(page.locator('#latency-chart-description')).toHaveText(/solid blue line and gateway is the dashed green line/i)
    await expect(page.locator('#latency-chart-description')).toHaveText(/data table below lists the same timestamps and values/i)
    await expect(page.locator('#packet-loss-chart-description')).toHaveText(/solid red line and gateway loss is the dashed amber line/i)

    // Latency table: oldest first, with actual values and "Not measured" for the missing gateway latency.
    const latencyTable = page.getByRole('table', { name: /Average latency in milliseconds for each persisted health snapshot/i })
    await expect(latencyTable.locator('tbody tr')).toHaveCount(3)
    const latencyTimes = await latencyTable.locator('time').evaluateAll((nodes) => nodes.map((node) => node.getAttribute('datetime')))
    expect(latencyTimes).toEqual([
      data.healthHistory.snapshots[2].snapshotTimestamp,
      data.healthHistory.snapshots[1].snapshotTimestamp,
      data.healthHistory.snapshots[0].snapshotTimestamp,
    ])
    const latencyRows = latencyTable.locator('tbody tr')
    await expect(latencyRows.nth(0)).toContainText('2.0 ms')
    await expect(latencyRows.nth(0)).toContainText('19.0 ms')
    await expect(latencyRows.nth(1)).toContainText('Not measured')
    await expect(latencyRows.nth(1)).toContainText('21.0 ms')
    await expect(latencyRows.nth(2)).toContainText('3.0 ms')
    await expect(latencyRows.nth(2)).toContainText('27.5 ms')
    // Visible, machine-readable timestamps (not just the short chart label).
    await expect(latencyTable.locator('tbody time').first()).not.toHaveText('')

    const lossTable = page.getByRole('table', { name: /Failed probe percentage for each persisted health snapshot/i })
    await expect(lossTable.locator('tbody tr')).toHaveCount(3)
    const lossTimes = await lossTable.locator('time').evaluateAll((nodes) => nodes.map((node) => node.getAttribute('datetime')))
    expect(lossTimes).toEqual(latencyTimes)
    const lossRows = lossTable.locator('tbody tr')
    await expect(lossRows.nth(0)).toContainText('12.5%')
    await expect(lossRows.nth(1)).toContainText('Not measured')
    await expect(lossRows.nth(1)).toContainText('0.0%')
    await expect(lossRows.nth(2)).toContainText('20.0%')

    await expect(page.getByRole('heading', { name: 'Chart data tables', exact: true })).toBeVisible()
    await expect(page.getByRole('region', { name: 'Latency history data' })).toHaveAttribute('tabindex', '0')
    await expect(page.getByText(/values are never interpolated or filled in/i)).toBeVisible()
    await expectNoHorizontalOverflow(page, 'health page with data tables')
    expect(runtime.errors).toEqual([])
  })

  test('missing measurements are never charted as zero and produce an honest empty state', async ({ page }) => {
    const data = buildApiData()
    const emptySnapshot = {
      ...data.health,
      snapshotId: 14,
      gatewayLatency: undefined,
      externalLatency: undefined,
      gatewayPacketLoss: undefined,
      externalPacketLoss: undefined,
    }
    await installApiMock(page, {
      overrides: {
        health: { kind: 'json', body: emptySnapshot },
        healthHistory: { kind: 'json', body: { limit: 20, count: 1, snapshots: [emptySnapshot] } },
      },
    })

    await page.goto('/health')
    await expect(page.getByText('No chartable measurements yet')).toBeVisible()
    await expect(page.getByRole('table')).toHaveCount(0)
    await expect(page.getByRole('heading', { name: 'Chart data tables' })).toHaveCount(0)
    await expect(page.getByText('No measurement reported').first()).toBeVisible()
  })
})

test.describe('Overview behaviour', () => {
  test('recent activity links directly to report detail routes and existing links are preserved', async ({ page }) => {
    const api = await installApiMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    await expect(page.getByRole('img', { name: 'Latency history with 3 measured snapshots' })).toBeVisible()

    const activity = page.locator('.activity-item')
    await expect(activity).toHaveCount(3)
    await expect(activity.nth(0)).toHaveAttribute('href', '/sentinel/31')
    await expect(activity.nth(1)).toHaveAttribute('href', '/sentinel/30')
    await expect(activity.nth(2)).toHaveAttribute('href', '/sentinel/29')
    await expect(activity.nth(0)).toContainText('Possible upstream issue')

    await expect(page.getByRole('link', { name: 'Open network health' })).toHaveAttribute('href', '/health')
    await expect(page.getByRole('link', { name: /Device inventory/i })).toHaveAttribute('href', '/devices')
    await expect(page.getByRole('link', { name: /Health details/i })).toHaveAttribute('href', '/health')
    await expect(page.getByRole('link', { name: /All findings/i })).toHaveAttribute('href', '/sentinel')
    await expect(page.getByRole('link', { name: /View history/i })).toHaveAttribute('href', '/history')

    // Clicking a recent activity entry opens the report detail page directly.
    const beforeDetail = api.count('diagnosticDetail')
    await page.getByRole('link', { name: /Open diagnostic report #30/i }).click()
    await expect(page).toHaveURL(/\/sentinel\/30$/)
    await expect(page.getByRole('heading', { level: 1, name: 'Diagnostic report' })).toBeVisible()
    await expect(page.getByRole('heading', { level: 2, name: 'Report #30' })).toBeVisible()
    await expect(page.getByRole('heading', { level: 3, name: 'Context note' })).toBeVisible()
    await expect(page.locator('.nav-link[aria-current="page"]')).toContainText('Sentinel')
    expect(api.count('diagnosticDetail')).toBe(beforeDetail + 1)

    await page.getByRole('link', { name: 'Back to Sentinel' }).click()
    await expect(page).toHaveURL(/\/sentinel$/)
    await expect(page.getByRole('heading', { level: 2, name: 'Latest report' })).toBeVisible()
    expect(api.requests.filter((request) => request.name === 'unknown')).toEqual([])
    expect(runtime.errors).toEqual([])
  })

  test('health metrics render while history is still loading, and a history failure does not hide them', async ({ page }) => {
    // Case 1: latency history never resolves.
    await installApiMock(page, { overrides: { healthHistory: { kind: 'hang' } } })
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    await expect(page.getByText('27.5 ms').first()).toBeVisible()
    await expect(page.getByText('20.0%').first()).toBeVisible()
    await expect(page.getByText('Loading latency history')).toBeVisible()
    await expect(page.getByText('12.0 ms').first()).toBeVisible()
    await expect(page.getByText('ELEVATED').first()).toBeVisible()
    await expectNoHorizontalOverflow(page, 'overview with pending history')

    // Case 2: latency history fails; health data stays visible and the error has its own retry.
    // Unload first so background query timers cannot leak requests past the removed mock.
    await page.goto('about:blank')
    await page.unrouteAll({ behavior: 'ignoreErrors' })
    await installApiMock(page, { overrides: { healthHistory: { kind: 'abort' } } })
    await page.goto('/')
    await expect(page.getByText('History unavailable')).toBeVisible()
    await expect(page.getByText('27.5 ms').first()).toBeVisible()
    await expect(page.getByText('20.0%').first()).toBeVisible()
    await expect(page.getByText('No latency history yet')).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Try again: History unavailable' })).toBeVisible()
  })

  test('a failed health request is clearly different from a missing measurement and 404 snapshot', async ({ page }) => {
    const data = buildApiData()

    // Failed request, then successful retry.
    const api = await installApiMock(page, {
      overrides: {
        // The first attempt and its automatic retry fail; the manual retry (call 3) succeeds.
        health: ({ call, data: apiData }) => (call <= 2
          ? { kind: 'abort' }
          : { kind: 'json', body: apiData.health }),
        healthHistory: { kind: 'json', body: { limit: 20, count: 0, snapshots: [] } },
      },
    })
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'Health data unavailable' })).toBeVisible()
    await expect(page.getByText('Health request failed').first()).toBeVisible()
    await expect(page.getByText('Not reported')).toHaveCount(0)
    // The hero, metric cards, and health panel share one cached query: one request only.
    await expect.poll(() => api.count('health')).toBe(2)
    const retryButton = page.getByRole('button', { name: 'Retry health request' })
    await retryButton.click()
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    await expect(page.getByText('27.5 ms').first()).toBeVisible()
    await expect(page.getByText('Health request failed')).toHaveCount(0)
    await expect(page.getByText('20.0%').first()).toBeVisible()
    await expect.poll(() => api.count('health')).toBe(3)

    // 404 means no snapshot persisted yet, not an API failure.
    // Unload first so background query timers cannot leak requests past the removed mock.
    await page.goto('about:blank')
    await page.unrouteAll({ behavior: 'ignoreErrors' })
    await installApiMock(page, { overrides: notFoundOn('health', 'healthHistory') })
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'No health snapshot yet' })).toBeVisible()
    await expect(page.getByText('No health snapshot', { exact: true })).toBeVisible()
    await expect(page.getByText('Health data unavailable')).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Retry health request' })).toHaveCount(0)

    // A snapshot without latency/loss measurements is "Not reported", not a failed request.
    const withoutMeasurements = {
      ...data.health,
      gatewayLatency: undefined,
      externalLatency: undefined,
      gatewayPacketLoss: undefined,
      externalPacketLoss: undefined,
    }
    // Unload first so background query timers cannot leak requests past the removed mock.
    await page.goto('about:blank')
    await page.unrouteAll({ behavior: 'ignoreErrors' })
    await installApiMock(page, {
      overrides: {
        health: { kind: 'json', body: withoutMeasurements },
        healthHistory: { kind: 'json', body: { limit: 20, count: 0, snapshots: [] } },
      },
    })
    await page.goto('/')
    await expect(page.getByText('Not reported').first()).toBeVisible()
    await expect(page.getByText('Not included in this snapshot').first()).toBeVisible()
    await expect(page.getByText('Health request failed')).toHaveCount(0)
    await expect(page.getByText('Health data unavailable')).toHaveCount(0)
  })

  test('overview health freshness marks old snapshots stale while device monitoring is separate', async ({ page }) => {
    const data = buildApiData(Date.now() - 18 * 60_000)
    await installApiMock(page, { data })
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    const freshness = page.locator('.hero-updated')
    await expect(freshness).toContainText('Snapshot 20m old')
    await expect(freshness).toContainText('Stale')
    await expect(freshness).toHaveClass(/is-stale/)
    await expectNoHorizontalOverflow(page, 'overview stale snapshot')
  })
})

test.describe('route-level code splitting', () => {
  test('page chunks load on navigation only', async ({ page }) => {
    const chunkRequests: string[] = []
    page.on('request', (request) => {
      const url = request.url()
      if (url.includes('/assets/')) chunkRequests.push(url.split('/assets/')[1])
    })
    const chunkLoaded = (prefix: string) => chunkRequests.some((file) => file.startsWith(`${prefix}-`))

    const api = await installApiMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    await expect(page.getByRole('img', { name: 'Latency history with 3 measured snapshots' })).toBeVisible()
    await page.waitForLoadState('networkidle')

    // Initial load only fetched the overview route chunk and its lazy chart.
    expect(chunkLoaded('OverviewPage')).toBe(true)
    expect(chunkLoaded('LatencyTrendChart')).toBe(true)
    for (const prefix of ['DevicesPage', 'HealthPage', 'SentinelPage', 'SentinelDetailPage', 'HistoryPage', 'FeaturePlaceholder', 'HealthHistoryCharts']) {
      expect(chunkLoaded(prefix), `${prefix} chunk must not load before navigation`).toBe(false)
    }

    // Navigating to Devices fetches its chunk on demand.
    await openNavTarget(page, 'Devices')
    await expect(page.getByRole('heading', { level: 1, name: 'Devices' })).toBeVisible()
    await expect(page.getByText('work-laptop')).toBeVisible()
    expect(chunkLoaded('DevicesPage')).toBe(true)
    expect(chunkRequests.filter((file) => file.startsWith('DevicesPage-'))).toHaveLength(1)

    // Health fetches its own page chunk, then the lazy chart chunk.
    await openNavTarget(page, 'Network Health')
    await expect(page.getByRole('img', { name: 'Latency history across 3 snapshots' })).toBeVisible()
    await expect(page.getByRole('table', { name: /Average latency in milliseconds/i })).toBeVisible()
    expect(chunkLoaded('HealthPage')).toBe(true)
    expect(chunkLoaded('HealthHistoryCharts')).toBe(true)
    expect(chunkLoaded('HistoryPage')).toBe(false)

    await openNavTarget(page, 'History')
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    expect(chunkLoaded('HistoryPage')).toBe(true)
    expect(chunkLoaded('SentinelPage')).toBe(false)

    await openNavTarget(page, 'Sentinel')
    await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
    expect(chunkLoaded('SentinelPage')).toBe(true)
    expect(chunkLoaded('SentinelDetailPage')).toBe(false)

    await page.getByRole('link', { name: 'Open report details' }).click()
    await expect(page.getByRole('heading', { level: 2, name: 'Report #31' })).toBeVisible()
    await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
    expect(chunkLoaded('SentinelDetailPage')).toBe(true)
    await expect.poll(() => api.count('diagnosticDetail')).toBeGreaterThanOrEqual(1)

    await openNavTarget(page, 'Settings')
    await expect(page.getByRole('heading', { level: 2, name: 'Settings' })).toBeVisible()
    expect(chunkLoaded('FeaturePlaceholder')).toBe(true)

    // Every route chunk was fetched exactly once for the whole session.
    for (const prefix of ['OverviewPage', 'DevicesPage', 'HealthPage', 'HealthHistoryCharts', 'HistoryPage', 'SentinelPage', 'SentinelDetailPage', 'FeaturePlaceholder']) {
      expect(chunkRequests.filter((file) => file.startsWith(`${prefix}-`)), `${prefix} should be requested once`).toHaveLength(1)
    }
    expect(runtime.errors).toEqual([])
  })

  test('a delayed route chunk on initial load shows the accessible route loading fallback', async ({ page }) => {
    // Delay the History page chunk; a full page load waits for the lazy route, so
    // the Suspense fallback is committed before the page module resolves.
    await page.route(/\/assets\/HistoryPage-.*\.js$/, async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 1200))
      await route.continue()
    })
    await installApiMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/history', { waitUntil: 'commit' })
    const fallback = page.getByRole('status').filter({ hasText: 'Loading page…' })
    await expect(fallback).toBeVisible()

    await expect(page.getByRole('heading', { level: 1, name: 'History' })).toBeVisible()
    await expect(page.getByRole('heading', { level: 2, name: 'History timeline' })).toBeVisible()
    await expect(page.getByText('Snapshot #14')).toBeVisible()
    await expect(fallback).toHaveCount(0)
    expect(runtime.errors).toEqual([])
  })
})
