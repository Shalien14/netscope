import { existsSync } from 'node:fs'
import { defineConfig } from '@playwright/test'

/**
 * Browser tests run against the production build (`vite preview`) with every
 * `/api/v1/**` call mocked through Playwright routes. No Java backend is needed.
 *
 * By default the tests use an already-installed Chromium-family browser so no
 * browser download is required. Set PLAYWRIGHT_CHROMIUM_EXECUTABLE to point at
 * another Chrome/Chromium/Brave binary, or unset the auto-detection by setting
 * it to an empty string to use Playwright's own bundled browser.
 */
const bravePath = '/Applications/Brave Browser.app/Contents/MacOS/Brave Browser'
const macChromePath = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
const envExecutable = process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE
const executablePath = envExecutable !== undefined
  ? envExecutable || undefined
  : existsSync(bravePath)
    ? bravePath
    : existsSync(macChromePath)
      ? macChromePath
      : undefined

const baseURL = process.env.PLAYWRIGHT_BASE_URL ?? 'http://127.0.0.1:4173'
const useExistingServer = Boolean(process.env.PLAYWRIGHT_BASE_URL) || !process.env.CI

export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  retries: process.env.CI ? 1 : 0,
  workers: process.env.CI ? 1 : undefined,
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }]],
  outputDir: 'test-results',
  timeout: 45_000,
  expect: { timeout: 7_000 },
  use: {
    baseURL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off',
    launchOptions: executablePath ? { executablePath } : {},
  },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1440, height: 900 } } },
    { name: 'tablet', use: { viewport: { width: 768, height: 1024 } } },
    {
      name: 'mobile',
      use: {
        viewport: { width: 390, height: 844 },
        isMobile: true,
        hasTouch: true,
        deviceScaleFactor: 2,
      },
    },
  ],
  webServer: {
    command: 'npm run build && npm run preview -- --host 127.0.0.1 --port 4173 --strictPort',
    url: baseURL,
    reuseExistingServer: useExistingServer,
    timeout: 180_000,
    stdout: 'ignore',
    stderr: 'pipe',
  },
})
