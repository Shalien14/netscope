import { expect, test, type Page } from '@playwright/test'
import { failAllApi, installApiMock } from './support/api'
import { expectNoAxeViolations } from './support/axe'
import { waitForNetworkIdle } from './support/helpers'

const isDesktop = () => test.info().project.name === 'desktop'

const targets: Array<{ path: string; ready: (page: Page) => Promise<void> }> = [
  {
    path: '/',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'External connectivity is impaired.' })).toBeVisible()
      await expect(page.getByRole('img', { name: 'Latency history with 3 measured snapshots' })).toBeVisible()
    },
  },
  {
    path: '/devices',
    ready: async (page) => {
      await expect(page.getByText('work-laptop')).toBeVisible()
    },
  },
  {
    path: '/health',
    ready: async (page) => {
      await expect(page.getByRole('img', { name: 'Latency history across 3 snapshots' })).toBeVisible()
      await expect(page.getByRole('table', { name: /Average latency in milliseconds/i })).toBeVisible()
    },
  },
  {
    path: '/traffic',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Current rates' })).toBeVisible()
      await expect(page.getByRole('heading', { level: 2, name: 'Traffic sources' })).toBeVisible()
    },
  },
  {
    path: '/sentinel',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
    },
  },
  {
    path: '/sentinel/31',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'Report #31' })).toBeVisible()
      await expect(page.getByRole('heading', { level: 3, name: 'Possible upstream issue' })).toBeVisible()
    },
  },
  {
    path: '/history',
    ready: async (page) => {
      await expect(page.getByText('Snapshot #14')).toBeVisible()
      await expect(page.getByRole('tab', { name: 'All history' })).toBeVisible()
    },
  },
  {
    path: '/settings',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: 'System Management' })).toBeVisible()
    },
  },
  {
    path: '/this-route-does-not-exist',
    ready: async (page) => {
      await expect(page.getByRole('heading', { level: 2, name: "We couldn't find that page" })).toBeVisible()
    },
  },
]

test.describe('automated accessibility (axe)', () => {
  for (const target of targets) {
    test(`${target.path} has no axe violations`, async ({ page }) => {
      await installApiMock(page)
      await page.goto(target.path)
      await target.ready(page)
      if (target.path !== '/traffic') await waitForNetworkIdle(page)
      await expectNoAxeViolations(page, `${target.path} (${test.info().project.name})`)
    })
  }

  test('history filtered tab and pagination controls have no axe violations', async ({ page }) => {
    await installApiMock(page)
    await page.goto('/history?limit=50&tab=diagnostics')
    await expect(page.getByText('Report #31').first()).toBeVisible()
    await expect(page.getByRole('tab', { name: 'Diagnostic history' })).toHaveAttribute('aria-selected', 'true')
    await expectNoAxeViolations(page, `history filtered (${test.info().project.name})`)
  })

  test('overview API-unavailable error state has no axe violations', async ({ page }) => {
    await installApiMock(page, { overrides: failAllApi('abort') })
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 2, name: 'Health data unavailable' })).toBeVisible()
    await expect(page.getByText('History unavailable').first()).toBeVisible()
    await expect(page.getByText('No saved reports')).toHaveCount(0)
    await expectNoAxeViolations(page, `overview API unavailable (${test.info().project.name})`)
  })

  test('open navigation drawer on tablet/mobile has no axe violations', async ({ page }) => {
    test.skip(isDesktop(), 'Drawer only exists at tablet and mobile viewports')
    await installApiMock(page)
    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()
    await page.getByRole('button', { name: 'Open navigation menu' }).click()
    const dialog = page.getByRole('dialog', { name: 'Navigation menu' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('link', { name: 'Devices', exact: true })).toBeFocused()
    await expectNoAxeViolations(page, `open navigation drawer (${test.info().project.name})`)
  })

  test('collapsed desktop sidebar has no axe violations', async ({ page }) => {
    test.skip(!isDesktop(), 'Desktop-only sidebar')
    await installApiMock(page)
    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()
    await page.getByRole('button', { name: 'Collapse sidebar' }).click()
    await expect(page.locator('.dashboard-shell')).toHaveClass(/dashboard-collapsed/)
    await expectNoAxeViolations(page, 'desktop collapsed sidebar')
  })
})
