import { expect, type Page } from '@playwright/test'

export interface RuntimeErrorTracker {
  errors: string[]
  clear: () => void
}

/**
 * Collects uncaught page errors and console errors. `allowResourceErrors`
 * ignores the browser's generic "Failed to load resource" console message so
 * intended 4xx/aborted API responses can be tested without masking JS errors.
 */
export function trackRuntimeErrors(page: Page, options: { allowResourceErrors?: boolean } = {}): RuntimeErrorTracker {
  const errors: string[] = []
  page.on('pageerror', (error) => {
    errors.push(`pageerror: ${error.message}`)
  })
  page.on('console', (message) => {
    if (message.type() !== 'error') return
    const text = message.text()
    if (options.allowResourceErrors && /Failed to load resource/i.test(text)) return
    errors.push(`console.error: ${text}`)
  })
  return {
    errors,
    clear: () => {
      errors.length = 0
    },
  }
}

/** Fails with a detailed message if the document scrolls horizontally at the current viewport. */
export async function expectNoHorizontalOverflow(page: Page, label: string) {
  const metrics = await page.evaluate(() => {
    const root = document.documentElement
    const body = document.body
    return {
      innerWidth: window.innerWidth,
      rootClientWidth: root.clientWidth,
      rootScrollWidth: root.scrollWidth,
      bodyScrollWidth: body.scrollWidth,
    }
  })
  expect(
    metrics.rootScrollWidth,
    `${label}: document scrollWidth ${metrics.rootScrollWidth} exceeds viewport width ${metrics.innerWidth} (client ${metrics.rootClientWidth})`,
  ).toBeLessThanOrEqual(metrics.rootClientWidth + 1)
  expect(
    metrics.bodyScrollWidth,
    `${label}: body scrollWidth ${metrics.bodyScrollWidth} exceeds viewport width ${metrics.innerWidth}`,
  ).toBeLessThanOrEqual(metrics.innerWidth + 1)
}

export async function waitForNetworkIdle(page: Page) {
  await page.waitForLoadState('networkidle')
}

/** Current document scrollWidth check for debugging (returns a compact object). */
export async function overflowReport(page: Page) {
  return page.evaluate(() => {
    const viewport = window.innerWidth
    const offenders: Array<{ tag: string; className: string; right: number; width: number }> = []
    for (const element of Array.from(document.querySelectorAll<HTMLElement>('body *'))) {
      const style = getComputedStyle(element)
      if (style.display === 'none' || style.visibility === 'hidden') continue
      if (style.position === 'fixed') continue
      const rect = element.getBoundingClientRect()
      if (rect.width === 0 || rect.height === 0) continue
      if (rect.right > viewport + 1) {
        // Ignore elements inside an explicitly horizontally scrollable ancestor.
        let ancestor = element.parentElement
        let scrollable = false
        while (ancestor) {
          const ancestorStyle = getComputedStyle(ancestor)
          if (['auto', 'scroll', 'hidden'].includes(ancestorStyle.overflowX)) {
            scrollable = true
            break
          }
          ancestor = ancestor.parentElement
        }
        if (!scrollable) {
          offenders.push({
            tag: element.tagName.toLowerCase(),
            className: typeof element.className === 'string' ? element.className : '',
            right: Math.round(rect.right),
            width: Math.round(rect.width),
          })
        }
      }
    }
    return { viewport, rootScrollWidth: document.documentElement.scrollWidth, offenders: offenders.slice(0, 10) }
  })
}
