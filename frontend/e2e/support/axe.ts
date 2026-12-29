import AxeBuilder from '@axe-core/playwright'
import { expect, type Page } from '@playwright/test'

export interface AxeOptions {
  include?: string[]
  exclude?: string[]
  /** WCAG tags to run; defaults to the standard WCAG 2.0/2.1 A + AA rule set plus best practices. */
  tags?: string[]
}

export interface AxeSummary {
  violations: Array<{
    id: string
    impact: string | null | undefined
    help: string
    targets: string[]
    details?: string[]
  }>
}

export async function runAxe(page: Page, options: AxeOptions = {}): Promise<AxeSummary> {
  let builder = new AxeBuilder({ page }).withTags(
    options.tags ?? ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'],
  )
  for (const selector of options.include ?? []) builder = builder.include(selector)
  for (const selector of options.exclude ?? []) builder = builder.exclude(selector)
  const results = await builder.analyze()
  return {
    violations: results.violations.map((violation) => ({
      id: violation.id,
      impact: violation.impact,
      help: violation.help,
      targets: violation.nodes.map((node) => node.target.join(' ')),
      details: violation.nodes.slice(0, 8).map((node) => {
        const data = node.any?.[0]?.data as { contrastRatio?: number; fgColor?: string; bgColor?: string } | undefined
        const contrast = data?.contrastRatio
          ? ` contrast ${data.contrastRatio} (${data.fgColor} on ${data.bgColor})`
          : ''
        return `${node.target.join(' ')}${contrast}`
      }),
    })),
  }
}

/** Asserts there are no axe violations at all, with a readable failure diff. */
export async function expectNoAxeViolations(page: Page, label: string, options: AxeOptions = {}) {
  const summary = await runAxe(page, options)
  expect(summary.violations, `Accessibility violations on ${label}: ${JSON.stringify(summary.violations, null, 2)}`).toEqual([])
}
