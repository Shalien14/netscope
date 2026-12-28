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
} from 'lucide-react'
import { cx } from '../../lib/utils/format'

const navigation = [
  { label: 'Overview', path: '/', icon: CircleGauge },
  { label: 'Devices', path: '/devices', icon: Cpu },
  { label: 'Network Health', path: '/health', icon: ChartNoAxesCombined },
  { label: 'Sentinel', path: '/sentinel', icon: ShieldAlert },
  { label: 'History', path: '/history', icon: Clock3 },
  { label: 'Settings', path: '/settings', icon: Settings2 },
]

export function Sidebar({
  collapsed,
  mobileOpen,
  onToggle,
  onNavigate,
}: {
  collapsed: boolean
  mobileOpen: boolean
  onToggle: () => void
  onNavigate: () => void
}) {
  return (
    <>
      {mobileOpen && <button className="mobile-scrim" aria-label="Close navigation menu" onClick={onNavigate} />}
      <aside className={cx('sidebar', collapsed && 'sidebar-collapsed', mobileOpen && 'sidebar-mobile-open')}>
        <div className="brand-lockup">
          <div className="brand-mark"><Activity size={21} strokeWidth={2.4} aria-hidden="true" /></div>
          <div className="brand-copy"><span className="brand-name">NetScope</span><span className="brand-tagline">NETWORK INTELLIGENCE</span></div>
          <button className="collapse-button" onClick={onToggle} aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'} aria-expanded={!collapsed}>
            <ChevronLeft size={16} aria-hidden="true" />
          </button>
        </div>

        <div className="nav-caption">WORKSPACE</div>
        <nav aria-label="Main navigation" className="primary-nav">
          {navigation.map(({ label, path, icon: Icon }) => (
            <NavLink
              key={path}
              to={path}
              end={path === '/'}
              onClick={onNavigate}
              aria-label={label}
              title={collapsed ? label : undefined}
              className={({ isActive }) => cx('nav-link', isActive && 'nav-link-active')}
            >
              <Icon size={18} strokeWidth={1.8} aria-hidden="true" />
              <span className="nav-label">{label}</span>
              {label === 'Overview' && <span className="nav-active-dot" aria-hidden="true" />}
            </NavLink>
          ))}
        </nav>

        <div className="sidebar-bottom">
          <div className="sidebar-note" aria-label="NetScope tagline">
            <Network size={15} aria-hidden="true" />
            <span>See Your Network.<br />Understand Everything.</span>
          </div>
          <div className="sidebar-version">NETSCOPE · LOCAL INSTANCE</div>
        </div>
      </aside>
    </>
  )
}
