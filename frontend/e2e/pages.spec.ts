import { expect, test, type Page } from '@playwright/test'
import { failAllApi, installApiMock, notFoundOn } from './support/api'
import { expectNoHorizontalOverflow, overflowReport, trackRuntimeErrors, waitForNetworkIdle } from './support/helpers'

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

interface PageCase {
  path: string
  title: string
  ready: (page: Page) => Promise<void>
}

const pageCases: PageCase[] = [
  {
    path: '/',
    title: 'Network overview',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
      await expect(page.getByText('27.5 ms').first()).toBeVisible()
      await expect(page.getByRole('img', { name: 'Latency history with 3 measured snapshots' })).toBeVisible()
    },
  },
  {
    path: '/devices',
    title: 'Devices',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Device inventory' })).toBeVisible()
      await expect(page.getByText('work-laptop')).toBeVisible()
    },
  },
  {
    path: '/health',
    title: 'Network health',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
      await expect(page.getByRole('img', { name: 'Latency history across 3 snapshots' })).toBeVisible()
      await expect(page.getByRole('table', { name: /Average latency in milliseconds/i })).toBeVisible()
    },
  },
  {
    path: '/traffic',
    title: 'Traffic intelligence',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Current rates' })).toBeVisible()
      await expect(page.getByText('Host interface counters cannot identify devices.').first()).toBeVisible()
    },
  },
  {
    path: '/sentinel',
    title: 'Sentinel',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Latest report' })).toBeVisible()
      await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
      await expect(page.getByText('Report #31').first()).toBeVisible()
    },
  },
  {
    path: '/sentinel/31',
    title: 'Diagnostic report',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Report #31' })).toBeVisible()
      await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
    },
  },
  {
    path: '/history',
    title: 'History',
    ready: async (page) => {
      await expect(page.getByText('Snapshot #14')).toBeVisible()
      await expect(page.getByText('Report #31').first()).toBeVisible()
      await expect(page.getByRole('tab', { name: 'All history' })).toHaveAttribute('aria-selected', 'true')
    },
  },
  {
    path: '/settings',
    title: 'Settings',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Settings' })).toBeVisible()
      await expect(page.getByText(/Dashboard connection settings use environment configuration/i)).toBeVisible()
    },
  },
  {
    path: '/this-route-does-not-exist',
    title: 'Page not found',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: "We couldn't find that page" })).toBeVisible()
      await expect(page.getByRole('link', { name: /Back to overview/i })).toHaveAttribute('href', '/')
    },
  },
]

test.describe('pages across desktop, tablet, and mobile viewports', () => {
  for (const pageCase of pageCases) {
    test(`${pageCase.path} renders without console errors or horizontal overflow`, async ({ page }) => {
      const api = await installApiMock(page)
      const runtime = trackRuntimeErrors(page)

      await page.goto(pageCase.path)
      await expect(page.getByRole('heading', { level: 1, name: pageCase.title })).toBeVisible()
      await pageCase.ready(page)
      if (pageCase.path !== '/traffic') await waitForNetworkIdle(page)

      await expectNoHorizontalOverflow(page, `${pageCase.path} at ${test.info().project.name}`)

      // No unknown API path was requested.
      expect(api.requests.filter((request) => request.name === 'unknown')).toEqual([])
      expect(runtime.errors).toEqual([])
    })
  }
})

test.describe('loading states', () => {
  test('shows loading placeholders while API responses are delayed, then renders content', async ({ page }) => {
    await installApiMock(page, { delayMs: 600 })
    const runtime = trackRuntimeErrors(page)

    // Initial load of the overview: its shared queries are pending.
    await page.goto('/')
    await expect(page.getByText('Loading latest network health').first()).toBeVisible()
    await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
    await expect(page.getByRole('img', { name: 'Latency history with 3 measured snapshots' })).toBeVisible()

    // Initial load of Devices: the inventory query has not been cached yet, so its
    // loading placeholder renders before the delayed API response arrives.
    await page.goto('/devices')
    await expect(page.getByRole('heading', { level: 1, name: 'Devices' })).toBeVisible()
    await expect(page.getByText('Loading device inventory')).toBeVisible()
    await expect(page.getByText('work-laptop')).toBeVisible()
    await expectNoHorizontalOverflow(page, 'devices after delayed load')

    // Navigating to Sentinel reuses the cached overview queries, but opening a report
    // detail starts a fresh detail query with its own loading placeholder.
    await openNavTarget(page, 'Sentinel')
    await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
    await page.getByRole('link', { name: 'Open report details' }).click()
    await expect(page.getByText('Loading diagnostic report #31')).toBeVisible()
    await expect(page.getByRole('heading', { level: 2, name: 'Report #31' })).toBeVisible()
    expect(runtime.errors).toEqual([])
  })
})

test.describe('API unavailable states', () => {
  test('every page shows an explicit error state when the API cannot be reached', async ({ page }) => {
    await installApiMock(page, { overrides: failAllApi('abort') })
    const runtime = trackRuntimeErrors(page, { allowResourceErrors: true })

    // Overview
    await page.goto('/')
    await expect(page.getByText('API connection unavailable.')).toBeVisible()
    await expect(page.getByRole('heading', { level: 2, name: 'Health data unavailable' })).toBeVisible()
    await expect(page.getByText('Health request failed').first()).toBeVisible()
    await expect(page.getByText('Device list unavailable').first()).toBeVisible()
    await expect(page.getByText('History unavailable').first()).toBeVisible()
    await expect(page.getByText('No saved reports')).toHaveCount(0)
    await expectNoHorizontalOverflow(page, 'overview API unavailable')

    // Devices
    await page.goto('/devices')
    await expect(page.getByText('Device data unavailable')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Try again: Device data unavailable' })).toBeVisible()
    await expectNoHorizontalOverflow(page, 'devices API unavailable')

    // Health
    await page.goto('/health')
    await expect(page.getByText('Health data unavailable')).toBeVisible()
    await expect(page.getByText('Health history unavailable')).toBeVisible()
    await expectNoHorizontalOverflow(page, 'health API unavailable')

    // Sentinel list
    await page.goto('/sentinel')
    await expect(page.getByText('Diagnostic data unavailable')).toBeVisible()
    await expect(page.getByText('Diagnostic history unavailable')).toBeVisible()
    await expectNoHorizontalOverflow(page, 'sentinel API unavailable')

    // Sentinel detail
    await page.goto('/sentinel/31')
    await expect(page.getByText('Report unavailable')).toBeVisible()
    await expectNoHorizontalOverflow(page, 'sentinel detail API unavailable')

    // History
    await page.goto('/history')
    await expect(page.getByText('Health history unavailable')).toBeVisible()
    await expect(page.getByText('Diagnostic history unavailable')).toBeVisible()
    await expect(page.getByText('No history yet')).toHaveCount(0)
    await expectNoHorizontalOverflow(page, 'history API unavailable')

    // Only genuine JavaScript errors fail this test; resource failures are expected here.
    expect(runtime.errors).toEqual([])
  })
})

test.describe('404 / not yet persisted states', () => {
  test('distinguishes 404 "nothing persisted yet" from API failures on every page', async ({ page }) => {
    await installApiMock(page, {
      overrides: notFoundOn('health', 'healthHistory', 'diagnostics', 'diagnosticHistory'),
    })
    const runtime = trackRuntimeErrors(page, { allowResourceErrors: true })

    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'No health snapshot yet' })).toBeVisible()
    await expect(page.getByText('No health snapshot', { exact: true })).toBeVisible()
    await expect(page.getByText('No report available')).toBeVisible()
    await expect(page.getByText('No saved reports')).toBeVisible()
    await expect(page.getByText('Health data unavailable')).toHaveCount(0)
    await expect(page.getByText('Report unavailable')).toHaveCount(0)

    await page.goto('/health')
    await expect(page.getByText('No health snapshot available')).toBeVisible()
    await expect(page.getByText('No health history yet')).toBeVisible()
    await expect(page.getByText('Health data unavailable')).toHaveCount(0)

    await page.goto('/sentinel')
    await expect(page.getByText('No diagnostic report available')).toBeVisible()
    await expect(page.getByText('No diagnostic history yet')).toBeVisible()
    await expect(page.getByText('Diagnostic data unavailable')).toHaveCount(0)

    await page.goto('/sentinel/999')
    await expect(page.getByText('Report not found')).toBeVisible()

    await page.goto('/history')
    await expect(page.getByText('No history yet')).toBeVisible()
    await expect(page.getByText('Health history unavailable')).toHaveCount(0)

    expect(runtime.errors).toEqual([])
  })
})

test('debug helper reports offending elements when overflow exists', async ({ page }) => {
  // A deliberately overflowing element proves the overflow detector works at every viewport.
  await installApiMock(page)
  await page.goto('/settings')
  await expect(page.getByRole('heading', { level: 2, name: 'Settings' })).toBeVisible()
  await page.evaluate(() => {
    const wide = document.createElement('div')
    wide.style.width = '3000px'
    wide.style.height = '4px'
    document.querySelector('main')?.appendChild(wide)
  })
  const report = await overflowReport(page)
  expect(report.rootScrollWidth).toBeGreaterThan(report.viewport)
  expect(report.offenders.length).toBeGreaterThan(0)
})
