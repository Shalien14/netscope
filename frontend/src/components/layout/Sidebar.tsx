import { useEffect, useRef } from 'react'
import { NavLink } from 'react-router'
import {
  Activity,
  ChartNoAxesCombined,
  ChevronLeft,
  CircleGauge,
  Clock3,
  Cpu,
  Network,
  Settings2,
  ShieldAlert,
  Waypoints,
  X,
} from 'lucide-react'
import { cx } from '../../lib/utils/format'

export const SIDEBAR_ID = 'app-sidebar'

const navigation = [
  { label: 'Overview', path: '/', icon: CircleGauge },
  { label: 'Devices', path: '/devices', icon: Cpu },
  { label: 'Network Health', path: '/health', icon: ChartNoAxesCombined },
  { label: 'Traffic', path: '/traffic', icon: Waypoints },
  { label: 'Sentinel', path: '/sentinel', icon: ShieldAlert },
  { label: 'History', path: '/history', icon: Clock3 },
  { label: 'Settings', path: '/settings', icon: Settings2 },
]

function getFocusable(container: HTMLElement | null): HTMLElement[] {
  if (!container) return []
  return Array.from(container.querySelectorAll<HTMLElement>('a[href], button:not([disabled])'))
    .filter((element) => element.tabIndex !== -1 && element.getAttribute('aria-hidden') !== 'true')
}

export function Sidebar({
  collapsed,
  mobileOpen,
  onToggle,
  onCloseMobile,
}: {
  collapsed: boolean
  mobileOpen: boolean
  onToggle: () => void
  onCloseMobile: () => void
}) {
  const sidebarRef = useRef<HTMLElement>(null)
  // A modal drawer uses role="dialog" (which is not allowed on <aside>), while the
  // desktop sidebar keeps its complementary landmark semantics.
  const Root = mobileOpen ? 'div' : 'aside'
  const closeRef = useRef(onCloseMobile)
  closeRef.current = onCloseMobile

  // Mobile drawer as a modal dialog: move focus in, trap Tab, close on Escape.
  useEffect(() => {
    if (!mobileOpen) return
    const sidebar = sidebarRef.current
    const activeLink = sidebar?.querySelector<HTMLElement>('.nav-link[aria-current="page"]')
    const focusTarget = activeLink ?? getFocusable(sidebar)[0] ?? sidebar
    focusTarget?.focus()

    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        event.preventDefault()
        closeRef.current()
        return
      }
      if (event.key !== 'Tab') return
      const focusable = getFocusable(sidebar)
      if (focusable.length === 0) {
        event.preventDefault()
        sidebar?.focus()
        return
      }
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      const active = document.activeElement
      const inside = sidebar?.contains(active) ?? false
      if (event.shiftKey && (!inside || active === first)) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && (!inside || active === last)) {
        event.preventDefault()
        first.focus()
      }
    }

    document.addEventListener('keydown', handleKeyDown)
    return () => document.removeEventListener('keydown', handleKeyDown)
  }, [mobileOpen])

  return (
    <>
      {mobileOpen && (
        <div
          className="mobile-scrim"
          aria-hidden="true"
          data-testid="navigation-scrim"
          onClick={onCloseMobile}
        />
      )}
      <Root
        id={SIDEBAR_ID}
        ref={(node) => { sidebarRef.current = node }}
        tabIndex={-1}
        className={cx('sidebar', collapsed && 'sidebar-collapsed', mobileOpen && 'sidebar-mobile-open')}
        aria-label={mobileOpen ? 'Navigation menu' : 'Sidebar'}
        role={mobileOpen ? 'dialog' : undefined}
        aria-modal={mobileOpen ? true : undefined}
      >
        <div className="brand-lockup">
          <div className="brand-mark"><Activity size={21} strokeWidth={2.4} aria-hidden="true" /></div>
          <div className="brand-copy"><span className="brand-name">NetScope</span><span className="brand-tagline">NETWORK INTELLIGENCE</span></div>
          {mobileOpen ? (
            <button
              type="button"
              className="mobile-close-button"
              onClick={onCloseMobile}
              aria-label="Close navigation menu"
            >
              <X size={17} aria-hidden="true" />
            </button>
          ) : (
            <button
              type="button"
              className="collapse-button"
              onClick={onToggle}
              aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
              aria-expanded={!collapsed}
              aria-controls={SIDEBAR_ID}
            >
              <ChevronLeft size={16} aria-hidden="true" />
            </button>
          )}
        </div>

        <div className="nav-caption">WORKSPACE</div>
        <nav aria-label="Main navigation" className="primary-nav">
          {navigation.map(({ label, path, icon: Icon }) => (
            <NavLink
              key={path}
              to={path}
              end={path === '/'}
              onClick={mobileOpen ? onCloseMobile : undefined}
              aria-label={label}
              title={collapsed && !mobileOpen ? label : undefined}
              className={({ isActive }) => cx('nav-link', isActive && 'nav-link-active')}
            >
              <Icon size={18} strokeWidth={1.8} aria-hidden="true" />
              <span className="nav-label">{label}</span>
              {path === '/' && <span className="nav-active-dot" aria-hidden="true" />}
            </NavLink>
          ))}
        </nav>

        <div className="sidebar-bottom">
          <div className="sidebar-note">
            <Network size={15} aria-hidden="true" />
            <span>See Your Network.<br />Understand Everything.</span>
          </div>
          <div className="sidebar-version">NETSCOPE · LOCAL INSTANCE</div>
        </div>
      </Root>
    </>
  )
}
