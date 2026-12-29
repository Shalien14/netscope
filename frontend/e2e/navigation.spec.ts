import { expect, test, type Page } from '@playwright/test'
import { installApiMock } from './support/api'
import { expectNoHorizontalOverflow, trackRuntimeErrors } from './support/helpers'

const isDesktop = () => test.info().project.name === 'desktop'

/** Navigates using the primary navigation, opening the mobile drawer when needed. */
async function navigateTo(page: Page, label: string, path: string) {
  if (isDesktop()) {
    await page.getByRole('link', { name: label, exact: true }).click()
  } else {
    const trigger = page.getByRole('button', { name: 'Open navigation menu' })
    await trigger.click()
    const dialog = page.getByRole('dialog', { name: 'Navigation menu' })
    await expect(dialog).toBeVisible()
    await dialog.getByRole('link', { name: label, exact: true }).click()
    await expect(dialog).toBeHidden()
  }
  await expect(page).toHaveURL(new RegExp(`${path.replace('/', '\\/')}$`))
}

test.describe('primary navigation', () => {
  test('visits every page through navigation and updates the active link and heading', async ({ page }) => {
    await installApiMock(page)
    const runtime = trackRuntimeErrors(page)
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 1, name: 'Network overview' })).toBeVisible()
    await expect(page.getByRole('img', { name: 'Latency history with 3 measured snapshots' })).toBeVisible()

    const stops: Array<{ label: string; path: string; heading: string; readyText: string }> = [
      { label: 'Devices', path: '/devices', heading: 'Devices', readyText: 'Device inventory' },
      { label: 'Network Health', path: '/health', heading: 'Network health', readyText: 'Chart data tables' },
      { label: 'Traffic', path: '/traffic', heading: 'Traffic intelligence', readyText: 'Traffic summaries' },
      { label: 'Sentinel', path: '/sentinel', heading: 'Sentinel', readyText: 'Latest report' },
      { label: 'History', path: '/history', heading: 'History', readyText: 'History timeline' },
      { label: 'Settings', path: '/settings', heading: 'Settings', readyText: 'Dashboard connection settings' },
      { label: 'Overview', path: '/', heading: 'Network overview', readyText: 'Network path' },
    ]

    for (const stop of stops) {
      await navigateTo(page, stop.label, stop.path)
      await expect(page.getByRole('heading', { level: 1, name: stop.heading })).toBeVisible()
      await expect(page.getByText(stop.readyText).first()).toBeVisible()
      await expectNoHorizontalOverflow(page, `${stop.path} after navigation`)
      if (isDesktop() || page.getByTestId('navigation-scrim').isHidden()) {
        // Active state is exposed on the navigation link (or in the closed drawer).
        const activeLink = page.locator('.nav-link[aria-current="page"]')
        await expect(activeLink).toHaveCount(1)
        await expect(activeLink).toContainText(stop.label)
      }
    }

    expect(runtime.errors).toEqual([])
  })

  test('skip link is the first tab stop and moves focus to main content', async ({ page }) => {
    await installApiMock(page)
    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()

    await page.keyboard.press('Tab')
    const skip = page.getByRole('link', { name: 'Skip to main content' })
    await expect(skip).toBeFocused()
    await expect(skip).toBeVisible()

    await page.keyboard.press('Enter')
    await expect(page.locator('#main-content')).toBeFocused()
    await expect(page).toHaveURL(/\/devices$/)
  })
})

test.describe('desktop sidebar', () => {
  test.beforeEach(() => {
    test.skip(!isDesktop(), 'Desktop-only sidebar behaviour')
  })

  test('keeps the collapsible desktop sidebar working without modal semantics', async ({ page }) => {
    await installApiMock(page)
    const runtime = trackRuntimeErrors(page)

    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()

    const sidebar = page.locator('#app-sidebar')
    await expect(sidebar).toBeVisible()
    await expect(sidebar).toHaveAttribute('aria-label', 'Sidebar')
    await expect(sidebar).not.toHaveAttribute('role', 'dialog')
    await expect(page.getByRole('button', { name: 'Open navigation menu' })).toBeHidden()
    await expect(page.getByTestId('navigation-scrim')).toHaveCount(0)
    await expect(page.locator('.main-column')).not.toHaveAttribute('inert', /.*/)

    const collapse = page.getByRole('button', { name: 'Collapse sidebar' })
    await expect(collapse).toHaveAttribute('aria-expanded', 'true')
    await collapse.click()

    await expect(page.locator('.dashboard-shell')).toHaveClass(/dashboard-collapsed/)
    const expand = page.getByRole('button', { name: 'Expand sidebar' })
    await expect(expand).toHaveAttribute('aria-expanded', 'false')
    // The grid column animates for ~180ms; wait for the transition to settle.
    await expect
      .poll(async () => sidebar.evaluate((element) => element.getBoundingClientRect().width))
      .toBeLessThan(100)

    // Navigation still works while collapsed and the sidebar stays collapsed across routes.
    await page.getByRole('link', { name: 'Network Health', exact: true }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Network health' })).toBeVisible()
    await expect(page.locator('.dashboard-shell')).toHaveClass(/dashboard-collapsed/)
    await expect(page.locator('.nav-link[aria-current="page"]')).toContainText('Network Health')
    const collapsedLink = page.getByRole('link', { name: 'Network Health', exact: true })
    await expect(collapsedLink).toHaveAttribute('title', 'Network Health')

    await expand.click()
    await expect(page.locator('.dashboard-shell')).not.toHaveClass(/dashboard-collapsed/)
    await expectNoHorizontalOverflow(page, 'desktop sidebar')
    expect(runtime.errors).toEqual([])
  })
})

test.describe('mobile navigation drawer', () => {
  test.beforeEach(() => {
    test.skip(isDesktop(), 'Drawer is used at tablet and mobile viewports')
  })

  test('opens with dialog semantics, moves focus in, traps Tab, and returns focus on Escape', async ({ page }) => {
    await installApiMock(page)
    const runtime = trackRuntimeErrors(page)
    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()

    const trigger = page.getByRole('button', { name: 'Open navigation menu' })
    await expect(trigger).toBeVisible()
    await expect(trigger).toHaveAttribute('aria-expanded', 'false')
    await expect(trigger).toHaveAttribute('aria-controls', 'app-sidebar')
    await expect(trigger).toHaveAttribute('aria-haspopup', 'dialog')
    await expect(page.getByRole('dialog')).toHaveCount(0)

    await trigger.click()
    const dialog = page.getByRole('dialog', { name: 'Navigation menu' })
    await expect(dialog).toBeVisible()
    await expect(dialog).toHaveAttribute('aria-modal', 'true')

    // Focus lands on the active navigation link inside the drawer.
    const activeLink = dialog.getByRole('link', { name: 'Devices', exact: true })
    await expect(activeLink).toBeFocused()
    await expect(activeLink).toHaveAttribute('aria-current', 'page')

    // Background content is inert and hidden from assistive technology.
    const mainColumn = page.locator('.main-column')
    await expect(mainColumn).toHaveAttribute('inert', /.*/)
    await expect(mainColumn).toHaveAttribute('aria-hidden', 'true')
    // While open, the trigger sits in the inert background, so reference it directly.
    await expect(page.locator('.mobile-menu-button')).toHaveAttribute('aria-expanded', 'true')

    // Focus trap: first control is the close button, last is Settings.
    const closeButton = dialog.getByRole('button', { name: 'Close navigation menu' })
    const lastLink = dialog.getByRole('link', { name: 'Settings', exact: true })
    await closeButton.focus()
    await page.keyboard.press('Shift+Tab')
    await expect(lastLink).toBeFocused()
    await page.keyboard.press('Tab')
    await expect(closeButton).toBeFocused()

    // Tabbing forward through all controls never escapes the drawer into background content.
    for (let index = 0; index < 10; index += 1) {
      await page.keyboard.press('Tab')
      const focusInside = await page.evaluate(() => Boolean(document.getElementById('app-sidebar')?.contains(document.activeElement)))
      expect(focusInside, 'focus stayed inside the drawer dialog').toBe(true)
    }

    await page.keyboard.press('Escape')
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await expect(trigger).toBeFocused()
    await expect(trigger).toHaveAttribute('aria-expanded', 'false')
    await expect(trigger).toHaveAccessibleName('Open navigation menu')
    await expect(mainColumn).not.toHaveAttribute('inert', /.*/)
    await expect(mainColumn).not.toHaveAttribute('aria-hidden', 'true')
    expect(runtime.errors).toEqual([])
  })

  test('navigation link, close button, scrim, and route changes all close the drawer', async ({ page }) => {
    await installApiMock(page)
    const runtime = trackRuntimeErrors(page)
    const viewport = page.viewportSize()
    if (!viewport) throw new Error('Viewport size is required')

    await page.goto('/devices')
    await expect(page.getByText('work-laptop')).toBeVisible()
    const trigger = page.getByRole('button', { name: 'Open navigation menu' })

    // 1. Clicking a navigation link closes the drawer and navigates.
    await trigger.click()
    let dialog = page.getByRole('dialog', { name: 'Navigation menu' })
    await dialog.getByRole('link', { name: 'History', exact: true }).click()
    await expect(dialog).toHaveCount(0)
    await expect(page).toHaveURL(/\/history$/)
    await expect(page.getByRole('heading', { level: 1, name: 'History' })).toBeVisible()
    await expect(trigger).toBeFocused()
    await expect(trigger).toHaveAttribute('aria-expanded', 'false')

    // 2. The close button closes the drawer and returns focus to the trigger.
    await page.waitForLoadState('networkidle')
    await trigger.click()
    dialog = page.getByRole('dialog', { name: 'Navigation menu' })
    await dialog.getByRole('button', { name: 'Close navigation menu' }).click()
    await expect(dialog).toHaveCount(0)
    await expect(trigger).toBeFocused()

    // 3. Clicking the scrim (outside the drawer panel) closes it.
    await trigger.click()
    await expect(page.getByRole('dialog', { name: 'Navigation menu' })).toBeVisible()
    await expectNoHorizontalOverflow(page, 'drawer open')
    await page.getByTestId('navigation-scrim').click({ position: { x: viewport.width - 16, y: 200 } })
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await expect(trigger).toBeFocused()

    // 4. Browser back/forward while open closes the drawer and restores focus.
    await trigger.click()
    await page.getByRole('dialog', { name: 'Navigation menu' }).getByRole('link', { name: 'Sentinel', exact: true }).click()
    await expect(page).toHaveURL(/\/sentinel$/)
    await trigger.click()
    await expect(page.getByRole('dialog')).toBeVisible()
    await page.goBack()
    await expect(page).toHaveURL(/\/history$/)
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await expect(trigger).toBeFocused()

    // Scroll locking is released after the drawer closes.
    const bodyOverflow = await page.evaluate(() => getComputedStyle(document.body).overflow)
    expect(bodyOverflow).not.toBe('hidden')

    expect(runtime.errors).toEqual([])
  })
})
