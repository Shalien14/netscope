import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { RouterProvider, createMemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { DashboardLayout } from './DashboardLayout'
import { queryKeys } from '../../lib/api/queries'
import { createTestQueryClient, makeSystem } from '../../test/fixtures'

afterEach(() => {
  cleanup()
  document.body.style.overflow = ''
  vi.unstubAllGlobals()
})

function renderLayout(initialPath = '/devices') {
  const client = createTestQueryClient()
  client.setQueryData(queryKeys.system, makeSystem())
  const router = createMemoryRouter(
    [
      {
        path: '/',
        element: <DashboardLayout />,
        children: [
          { index: true, element: <h2>Overview content</h2> },
          { path: 'devices', element: <h2>Devices content</h2> },
          { path: 'history', element: <h2>History content</h2> },
        ],
      },
    ],
    { initialEntries: [initialPath] },
  )
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
  return router
}

function openDrawer() {
  const trigger = screen.getByRole('button', { name: 'Open navigation menu' })
  return { trigger }
}

describe('Dashboard layout navigation drawer', () => {
  it('moves focus into the drawer, exposes dialog semantics, and marks background content inert', async () => {
    const user = userEvent.setup()
    renderLayout('/devices')

    const trigger = openDrawer().trigger
    expect(trigger).toHaveAttribute('aria-expanded', 'false')
    expect(trigger).toHaveAttribute('aria-controls', 'app-sidebar')
    expect(trigger).toHaveAttribute('aria-haspopup', 'dialog')
    const closedSidebar = document.getElementById('app-sidebar')
    expect(closedSidebar).not.toHaveAttribute('role', 'dialog')
    expect(closedSidebar).toHaveAttribute('aria-label', 'Sidebar')

    await user.click(trigger)

    const sidebar = screen.getByRole('dialog', { name: 'Navigation menu' })
    expect(sidebar).toHaveAttribute('aria-modal', 'true')
    expect(sidebar).toHaveAttribute('id', 'app-sidebar')
    expect(sidebar).toHaveClass('sidebar-mobile-open')

    // Focus moves to the currently active navigation link.
    const activeLink = within(sidebar).getByRole('link', { name: 'Devices' })
    expect(activeLink).toHaveAttribute('aria-current', 'page')
    await waitFor(() => expect(activeLink).toHaveFocus())

    // The menu trigger reflects the open state (it is inert while the modal is open);
    // the in-drawer close button is the keyboard-accessible close control.
    expect(trigger).toHaveAttribute('aria-expanded', 'true')
    expect(trigger).toHaveAccessibleName('Close navigation menu')
    expect(within(sidebar).getByRole('button', { name: 'Close navigation menu' })).toBeInTheDocument()
    expect(document.querySelectorAll('.mobile-menu-button')).toHaveLength(1)

    // Background content is inert and hidden from assistive tech, and scrolling is locked.
    const mainColumn = document.querySelector('.main-column')
    expect(mainColumn).toHaveAttribute('inert')
    expect(mainColumn).toHaveAttribute('aria-hidden', 'true')
    expect(document.body.style.overflow).toBe('hidden')
  })

  it('closes on Escape and returns focus to the menu trigger', async () => {
    const user = userEvent.setup()
    renderLayout('/devices')
    const trigger = openDrawer().trigger
    await user.click(trigger)
    await waitFor(() => expect(screen.getByRole('dialog')).toBeInTheDocument())

    await user.keyboard('{Escape}')

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(trigger).toHaveFocus()
    expect(trigger).toHaveAttribute('aria-expanded', 'false')
    expect(trigger).toHaveAccessibleName('Open navigation menu')
    expect(document.querySelector('.main-column')).not.toHaveAttribute('inert')
    expect(document.querySelector('.main-column')).not.toHaveAttribute('aria-hidden')
    expect(document.body.style.overflow).toBe('')
  })

  it('traps Tab and Shift+Tab focus inside the open drawer', async () => {
    const user = userEvent.setup()
    renderLayout('/devices')
    const trigger = openDrawer().trigger
    await user.click(trigger)
    const sidebar = screen.getByRole('dialog')
    const focusable = within(sidebar).getAllByRole('link')
    const closeButton = within(sidebar).getByRole('button', { name: 'Close navigation menu' })
    const lastLink = focusable[focusable.length - 1]

    // Shift+Tab from the first focusable wraps to the last one.
    closeButton.focus()
    await user.tab({ shift: true })
    expect(lastLink).toHaveFocus()

    // Tab from the last focusable wraps back to the first one.
    await user.tab()
    expect(closeButton).toHaveFocus()

    // Focus outside the drawer (if moved there programmatically) is pulled back into the drawer on Tab.
    sidebar.focus()
    await user.tab()
    expect(closeButton).toHaveFocus()
    expect(trigger).not.toHaveFocus()
  })

  it('closes the drawer when a navigation link is chosen and keeps the route content accessible', async () => {
    const user = userEvent.setup()
    const router = renderLayout('/devices')
    const trigger = openDrawer().trigger
    await user.click(trigger)

    const sidebar = screen.getByRole('dialog')
    await user.click(within(sidebar).getByRole('link', { name: 'History' }))

    expect(router.state.location.pathname).toBe('/history')
    expect(screen.getByRole('heading', { level: 2, name: 'History content' })).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await waitFor(() => expect(trigger).toHaveFocus())
    expect(trigger).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByRole('link', { name: 'History' })).toHaveAttribute('aria-current', 'page')
  })

  it('closes via the in-drawer close button and via the scrim', async () => {
    const user = userEvent.setup()
    renderLayout('/devices')
    const trigger = openDrawer().trigger

    await user.click(trigger)
    const closeButton = within(screen.getByRole('dialog')).getByRole('button', { name: 'Close navigation menu' })
    await user.click(closeButton)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await waitFor(() => expect(trigger).toHaveFocus())

    await user.click(trigger)
    const scrim = screen.getByTestId('navigation-scrim')
    expect(scrim).toHaveAttribute('aria-hidden', 'true')
    expect(scrim.querySelector('button, a')).toBeNull()
    await user.click(scrim)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await waitFor(() => expect(trigger).toHaveFocus())
  })

  it('closes automatically when the route changes while the drawer is open', async () => {
    const user = userEvent.setup()
    const router = renderLayout('/devices')
    await user.click(openDrawer().trigger)
    expect(screen.getByRole('dialog')).toBeInTheDocument()

    await router.navigate('/history')

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.getByRole('heading', { level: 2, name: 'History content' })).toBeInTheDocument()
    expect(document.body.style.overflow).toBe('')
  })

  it('keeps the desktop collapsible sidebar behaviour and non-modal semantics when the drawer is closed', async () => {
    const user = userEvent.setup()
    renderLayout('/devices')
    const shell = document.querySelector('.dashboard-shell')
    const sidebar = document.getElementById('app-sidebar')
    expect(shell).not.toHaveClass('dashboard-collapsed')
    expect(sidebar).not.toHaveAttribute('role')
    expect(sidebar).not.toHaveAttribute('aria-modal')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(document.querySelector('.mobile-scrim')).toBeNull()

    const collapse = screen.getByRole('button', { name: 'Collapse sidebar' })
    expect(collapse).toHaveAttribute('aria-expanded', 'true')
    expect(collapse).toHaveAttribute('aria-controls', 'app-sidebar')
    await user.click(collapse)

    expect(shell).toHaveClass('dashboard-collapsed')
    const expand = screen.getByRole('button', { name: 'Expand sidebar' })
    expect(expand).toHaveAttribute('aria-expanded', 'false')
    await user.click(expand)
    expect(shell).not.toHaveClass('dashboard-collapsed')
    // Navigation links remain present and usable in the desktop sidebar.
    expect(screen.getByRole('link', { name: 'Devices' })).toHaveAttribute('aria-current', 'page')
  })

  it('provides a skip link that moves focus to the main content without changing the route', async () => {
    const user = userEvent.setup()
    const router = renderLayout('/devices')
    const skip = screen.getByRole('link', { name: 'Skip to main content' })
    expect(skip).toHaveAttribute('href', '#main-content')

    skip.focus()
    await user.keyboard('{Enter}')

    expect(screen.getByRole('main')).toHaveFocus()
    expect(router.state.location.pathname).toBe('/devices')
  })
})
