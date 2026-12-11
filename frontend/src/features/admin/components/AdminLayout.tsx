import React, { useState, useEffect } from 'react'
import { NavLink, useLocation, useNavigate } from 'react-router-dom'
import {
  LayoutDashboard,
  Users,
  CreditCard,
  Layers,
  Cpu,
  BarChart3,
  HeartPulse,
  ScrollText,
  Settings,
  LogOut,
  Menu,
  X,
  ChevronLeft,
  ShieldCheck,
} from 'lucide-react'
import { useAuth } from '@/core/auth/authService'
import TalentPrepLogo from '@/shared/components/common/TalentPrepLogo'
import { cn } from '@/shared/utils/utils'

const adminNavItems = [
  { to: '/admin', label: 'Overview', icon: LayoutDashboard, end: true },
  { to: '/admin/users', label: 'Users', icon: Users, end: false },
  { to: '/admin/billing', label: 'Billing', icon: CreditCard, end: false },
  { to: '/admin/subscriptions', label: 'Subscriptions', icon: Layers, end: false },
  { to: '/admin/ai-usage', label: 'AI Usage & Costs', icon: Cpu, end: false },
  { to: '/admin/analytics', label: 'Analytics', icon: BarChart3, end: false },
  { to: '/admin/services', label: 'Service Health', icon: HeartPulse, end: false },
  { to: '/admin/audit-logs', label: 'Audit Logs', icon: ScrollText, end: false },
  { to: '/admin/settings', label: 'Admin Settings', icon: Settings, end: false },
]

interface AdminLayoutProps {
  title: string
  subtitle?: string
  actions?: React.ReactNode
  children: React.ReactNode
}

export default function AdminLayout({ title, subtitle, actions, children }: AdminLayoutProps) {
  const { user, logout } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()

  const [collapsed, setCollapsed] = useState<boolean>(() => {
    try {
      const saved = localStorage.getItem('talentprep_admin_sidebar_collapsed')
      return saved ? Boolean(JSON.parse(saved)) : false
    } catch {
      return false
    }
  })
  const [openForPath, setOpenForPath] = useState<string | null>(null)
  const mobileOpen = openForPath === location.pathname
  const [loggingOut, setLoggingOut] = useState(false)

  useEffect(() => {
    try {
      localStorage.setItem('talentprep_admin_sidebar_collapsed', JSON.stringify(collapsed))
    } catch {
      // ignore storage errors
    }
  }, [collapsed])

  const handleLogout = async () => {
    if (loggingOut) return
    setLoggingOut(true)
    try {
      await logout()
    } catch {
      setLoggingOut(false)
    }
  }

  return (
    <div className="min-h-screen w-full bg-[#FAF8F3] dark:bg-[#080908] text-[#080908] dark:text-[#FAF8F3] flex flex-col">
      {/* Desktop Admin Sidebar */}
      <aside
        className={cn(
          'hidden md:flex fixed top-0 left-0 z-40 h-screen flex-col bg-[#080908] text-[#FAF8F3] border-r border-[#1E201B] transition-all duration-200 select-none',
          collapsed ? 'w-16' : 'w-64'
        )}
      >
        <div
          className={cn(
            'flex items-center h-14 border-b border-[#1E201B] shrink-0',
            collapsed ? 'justify-center px-2' : 'justify-between px-4'
          )}
        >
          {collapsed ? (
            <button
              type="button"
              onClick={() => setCollapsed(false)}
              className="w-9 h-9 rounded-lg flex items-center justify-center text-[#D8D5CB] hover:bg-[#181A16] cursor-pointer"
              aria-label="Expand admin sidebar"
            >
              <Menu className="w-4.5 h-4.5" />
            </button>
          ) : (
            <>
              <button
                type="button"
                onClick={() => navigate('/admin')}
                className="flex items-center gap-2 cursor-pointer"
              >
                <TalentPrepLogo size="sm" inverted />
                <span className="px-1.5 py-0.5 rounded bg-[#CDF22B] text-[#080908] text-[9px] font-mono font-black uppercase">
                  ADMIN
                </span>
              </button>
              <button
                type="button"
                onClick={() => setCollapsed(true)}
                className="w-7 h-7 rounded-md flex items-center justify-center text-[#BDB9AF] hover:text-[#FAF8F3] hover:bg-[#181A16] cursor-pointer"
                aria-label="Collapse admin sidebar"
              >
                <ChevronLeft className="w-4 h-4" />
              </button>
            </>
          )}
        </div>

        <nav className="flex-1 px-2.5 py-3 space-y-1 overflow-y-auto" aria-label="Admin Navigation">
          {!collapsed && (
            <div className="px-2 pb-1.5">
              <span className="text-[10px] font-bold uppercase tracking-wider text-[#9B9E94]">
                Platform Control
              </span>
            </div>
          )}
          {adminNavItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              title={collapsed ? item.label : undefined}
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-2.5 rounded-lg h-9 text-xs font-medium transition-colors',
                  collapsed ? 'justify-center px-0' : 'px-3',
                  isActive
                    ? 'bg-[#CDF22B] text-[#080908] font-bold'
                    : 'text-[#D8D5CB] hover:bg-[#181A16] hover:text-[#FAF8F3]'
                )
              }
            >
              <item.icon className="w-4 h-4 shrink-0" />
              {!collapsed && <span className="truncate">{item.label}</span>}
            </NavLink>
          ))}
        </nav>

        <div className="px-2.5 py-3 border-t border-[#1E201B] space-y-2">
          {!collapsed && user && (
            <div className="px-2.5 py-2 rounded-lg bg-[#121311] border border-[#232621] space-y-1">
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-bold text-[#FAF8F3] truncate">{user.username || 'Admin'}</span>
                <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded bg-[#CDF22B]/15 text-[#CDF22B] font-mono text-[9px] font-bold">
                  <ShieldCheck className="w-2.5 h-2.5" />
                  ROLE_ADMIN
                </span>
              </div>
              <p className="text-[11px] text-[#9B9E94] truncate">{user.email}</p>
            </div>
          )}
          <button
            type="button"
            onClick={handleLogout}
            disabled={loggingOut}
            className={cn(
              'flex items-center gap-2.5 rounded-lg h-9 w-full text-xs font-medium text-[#D8D5CB] hover:bg-[#201414] hover:text-rose-400 transition-colors cursor-pointer',
              collapsed ? 'justify-center px-0' : 'px-3'
            )}
          >
            <LogOut className="w-4 h-4 shrink-0" />
            {!collapsed && <span>{loggingOut ? 'Logging out...' : 'Log out'}</span>}
          </button>
        </div>
      </aside>

      {/* Mobile Header */}
      <header className="sticky top-0 z-40 flex h-14 items-center justify-between border-b border-[#E5E0D5] dark:border-[#232621] bg-[#080908] text-[#FAF8F3] px-4 md:hidden">
        <div className="flex items-center gap-2.5">
          <button
            type="button"
            onClick={() => setOpenForPath((p) => (p === location.pathname ? null : location.pathname))}
            className="w-9 h-9 rounded-lg flex items-center justify-center hover:bg-[#181A16] cursor-pointer"
            aria-label="Toggle admin menu"
          >
            {mobileOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
          </button>
          <TalentPrepLogo size="sm" inverted />
          <span className="px-1.5 py-0.5 rounded bg-[#CDF22B] text-[#080908] text-[9px] font-mono font-black">
            ADMIN
          </span>
        </div>
        <button
          type="button"
          onClick={handleLogout}
          className="text-xs font-semibold text-rose-400 cursor-pointer"
        >
          Log out
        </button>
      </header>

      {/* Mobile Drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-50 md:hidden" onClick={() => setOpenForPath(null)}>
          <div className="absolute inset-0 bg-black/60" />
          <nav
            className="relative w-64 h-full bg-[#080908] text-[#FAF8F3] p-3 space-y-1 border-r border-[#1E201B] overflow-y-auto"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="px-2 py-2 border-b border-[#1E201B] mb-2">
              <p className="text-xs font-bold">{user?.username || 'Administrator'}</p>
              <p className="text-[11px] text-[#9B9E94] truncate">{user?.email}</p>
            </div>
            {adminNavItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                className={({ isActive }) =>
                  cn(
                    'flex items-center gap-2.5 rounded-lg h-9 px-3 text-xs font-medium',
                    isActive ? 'bg-[#CDF22B] text-[#080908] font-bold' : 'text-[#D8D5CB] hover:bg-[#181A16]'
                  )
                }
              >
                <item.icon className="w-4 h-4 shrink-0" />
                <span>{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </div>
      )}

      {/* Main Content */}
      <div
        className={cn(
          'flex-1 flex flex-col min-w-0 transition-[margin-left] duration-200',
          collapsed ? 'md:ml-16' : 'md:ml-64'
        )}
      >
        <main className="flex-1 w-full max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6 sm:py-8 space-y-6">
          <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 pb-5 border-b border-[#E5E0D5] dark:border-[#232621]">
            <div>
              <h1 className="font-heading font-black text-2xl sm:text-3xl text-[#080908] dark:text-[#FAF8F3] tracking-tight">
                {title}
              </h1>
              {subtitle && (
                <p className="text-xs sm:text-sm text-[#383B36] dark:text-[#BDB9AF] mt-1">{subtitle}</p>
              )}
            </div>
            {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
          </div>
          {children}
        </main>
      </div>
    </div>
  )
}
