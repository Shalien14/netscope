import { Suspense, useEffect, useRef, useState, type MouseEvent } from 'react'
import { LoaderCircle, Menu, RefreshCw } from 'lucide-react'
import { Outlet, useLocation } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { ApiConnectionStatus } from './ApiConnectionStatus'
import { RealtimeConnectionStatus } from './RealtimeConnectionStatus'
import { Sidebar, SIDEBAR_ID } from './Sidebar'
import { cx } from '../../lib/utils/format'

interface PageHeading {
  title: string
  subtitle: string
}

const pageTitles: Record<string, PageHeading> = {
  '/': { title: 'Network overview', subtitle: 'A clear read on your local network.' },
  '/devices': { title: 'Devices', subtitle: 'Known devices and their current reachability.' },
  '/health': { title: 'Network health', subtitle: 'Connectivity, latency, and quality measurements.' },
  '/traffic': { title: 'Traffic intelligence', subtitle: 'Measured usage, rates, attribution, and source health.' },
  '/sentinel': { title: 'Sentinel', subtitle: 'Explainable network diagnostics and evidence.' },
  '/history': { title: 'History', subtitle: 'Persisted health snapshots and diagnostic reports.' },
  '/settings': { title: 'Settings', subtitle: 'Dashboard connection preferences.' },
}

const reportDetailTitle: PageHeading = {
  title: 'Diagnostic report',
  subtitle: 'Sentinel findings, evidence, and recommended actions.',
}

const notFoundTitle: PageHeading = {
  title: 'Page not found',
  subtitle: 'The requested NetScope page does not exist.',
}

export function resolvePageHeading(pathname: string): PageHeading {
  const normalized = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname
  if (pageTitles[normalized]) return pageTitles[normalized]
  if (/^\/sentinel\/[^/]+$/.test(normalized)) return reportDetailTitle
  return notFoundTitle
}

function RouteFallback() {
  return (
    <div className="route-loading" role="status" aria-live="polite">
      <LoaderCircle size={20} className="spin" aria-hidden="true" />
      <span>Loading page…</span>
    </div>
  )
}

export function DashboardLayout() {
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  const [refreshing, setRefreshing] = useState(false)
  const location = useLocation()
  const queryClient = useQueryClient()
  const menuButtonRef = useRef<HTMLButtonElement>(null)
  const wasMobileOpen = useRef(false)
  const page = resolvePageHeading(location.pathname)

  // Navigating (including browser back/forward while the drawer is open) closes it.
  useEffect(() => {
    setMobileOpen(false)
  }, [location.pathname])

  // Modal drawer behaviour: lock background scrolling, and return focus to the
  // menu trigger whenever the drawer closes.
  useEffect(() => {
    if (mobileOpen) {
      wasMobileOpen.current = true
      const previousOverflow = document.body.style.overflow
      document.body.style.overflow = 'hidden'
      return () => {
        document.body.style.overflow = previousOverflow
      }
    }
    if (wasMobileOpen.current) {
      wasMobileOpen.current = false
      menuButtonRef.current?.focus()
    }
  }, [mobileOpen])

  async function refreshDashboard() {
    setRefreshing(true)
    try {
      await queryClient.refetchQueries({ type: 'active' })
    } finally {
      setRefreshing(false)
    }
  }

  function skipToMainContent(event: MouseEvent<HTMLAnchorElement>) {
    event.preventDefault()
    document.getElementById('main-content')?.focus()
  }

  return (
    <div className={cx('dashboard-shell', collapsed && 'dashboard-collapsed')}>
      <a className="skip-link" href="#main-content" onClick={skipToMainContent}>
        Skip to main content
      </a>
      <Sidebar
        collapsed={collapsed}
        mobileOpen={mobileOpen}
        onToggle={() => setCollapsed((value) => !value)}
        onCloseMobile={() => setMobileOpen(false)}
      />
      <div
        className="main-column"
        inert={mobileOpen ? true : undefined}
        aria-hidden={mobileOpen || undefined}
      >
        <header className="topbar">
          <div className="topbar-left">
            <button
              ref={menuButtonRef}
              type="button"
              className="mobile-menu-button"
              aria-label={mobileOpen ? 'Close navigation menu' : 'Open navigation menu'}
              aria-expanded={mobileOpen}
              aria-controls={SIDEBAR_ID}
              aria-haspopup="dialog"
              onClick={() => setMobileOpen(true)}
            >
              <Menu size={20} aria-hidden="true" />
            </button>
            <div className="page-heading">
              <p className="breadcrumb">NETSCOPE <span>/</span> MONITOR</p>
              <h1>{page.title}</h1>
              <p className="page-subtitle">{page.subtitle}</p>
            </div>
          </div>
          <div className="topbar-actions">
            <RealtimeConnectionStatus />
            <ApiConnectionStatus />
            <button className="refresh-button" onClick={refreshDashboard} disabled={refreshing} aria-label="Refresh dashboard data" title="Refresh dashboard data">
              <RefreshCw size={16} className={refreshing ? 'spin' : ''} aria-hidden="true" />
              <span>Refresh</span>
            </button>
          </div>
        </header>
        <main id="main-content" className="main-content" tabIndex={-1}>
          <Suspense fallback={<RouteFallback />}>
            <Outlet />
          </Suspense>
        </main>
        <footer className="app-footer"><span>NETSCOPE</span><span>Network visibility, with context.</span></footer>
      </div>
    </div>
  )
}
