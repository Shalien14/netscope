import { useState } from 'react'
import { Menu, RefreshCw } from 'lucide-react'
import { Outlet, useLocation } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { ApiConnectionStatus } from './ApiConnectionStatus'
import { Sidebar } from './Sidebar'
import { cx } from '../../lib/utils/format'

const pageTitles: Record<string, { title: string; subtitle: string }> = {
  '/': { title: 'Network overview', subtitle: 'A clear read on your local network.' },
  '/devices': { title: 'Devices', subtitle: 'Known devices and their current reachability.' },
  '/health': { title: 'Network health', subtitle: 'Connectivity, latency, and quality measurements.' },
  '/sentinel': { title: 'Sentinel', subtitle: 'Explainable network diagnostics and evidence.' },
  '/history': { title: 'History', subtitle: 'Persisted health snapshots and diagnostic reports.' },
  '/settings': { title: 'Settings', subtitle: 'Dashboard connection preferences.' },
}

export function DashboardLayout() {
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  const [refreshing, setRefreshing] = useState(false)
  const location = useLocation()
  const queryClient = useQueryClient()
  const page = pageTitles[location.pathname] ?? pageTitles['/']

  async function refreshDashboard() {
    setRefreshing(true)
    try {
      await queryClient.refetchQueries({ type: 'active' })
    } finally {
      setRefreshing(false)
    }
  }

  return (
    <div className={cx('dashboard-shell', collapsed && 'dashboard-collapsed')}>
      <Sidebar
        collapsed={collapsed}
        mobileOpen={mobileOpen}
        onToggle={() => setCollapsed((value) => !value)}
        onNavigate={() => setMobileOpen(false)}
      />
      <div className="main-column">
        <header className="topbar">
          <div className="topbar-left">
            <button className="mobile-menu-button" aria-label="Open navigation menu" aria-expanded={mobileOpen} onClick={() => setMobileOpen(true)}>
              <Menu size={20} aria-hidden="true" />
            </button>
            <div className="page-heading">
              <p className="breadcrumb">NETSCOPE <span>/</span> MONITOR</p>
              <h1>{page.title}</h1>
              <p className="page-subtitle">{page.subtitle}</p>
            </div>
          </div>
          <div className="topbar-actions">
            <ApiConnectionStatus />
            <button className="refresh-button" onClick={refreshDashboard} disabled={refreshing} aria-label="Refresh dashboard data" title="Refresh dashboard data">
              <RefreshCw size={16} className={refreshing ? 'spin' : ''} aria-hidden="true" />
              <span>Refresh</span>
            </button>
          </div>
        </header>
        <main id="main-content" className="main-content" tabIndex={-1}>
          <Outlet />
        </main>
        <footer className="app-footer"><span>NETSCOPE</span><span>Network visibility, with context.</span></footer>
      </div>
    </div>
  )
}
