import { useState } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../app/auth-context'
import { BrandLogo } from '../components/common/BrandLogo'
import { AppIcon, type AppIconName } from '../components/ui/AppIcon'
import { Badge } from '../components/ui/Badge'
import { Drawer } from '../components/ui/Drawer'
import { ThemeSelector } from '../components/ui/ThemeSelector'
import { cn } from '../lib/classNames'
import { ADMIN_ROUTE_TABLE } from '../routes/routeTable'

interface AdminNavGroup {
  heading: string
  items: ReadonlyArray<{ to: string; label: string; icon: AppIconName; badge?: string }>
}

const ADMIN_NAV_GROUPS: readonly AdminNavGroup[] = [
  {
    heading: 'Overview',
    items: [{ to: '/admin/dashboard', label: 'Dashboard', icon: 'barChart' }],
  },
  {
    heading: 'Catalog',
    items: [
      { to: '/admin/cities', label: 'Cities', icon: 'mapPin' },
      { to: '/admin/metadata', label: 'Genres, Langs & Formats', icon: 'tag' },
      { to: '/admin/movies', label: 'Movies & Cast', icon: 'film' },
      { to: '/admin/theaters', label: 'Theatres', icon: 'building' },
      { to: '/admin/screens', label: 'Screens', icon: 'building' },
      { to: '/admin/seats', label: 'Seats & Categories', icon: 'ticket' },
    ],
  },
  {
    heading: 'Operations',
    items: [
      { to: '/admin/shows', label: 'Shows & Pricing', icon: 'calendar' },
      { to: '/admin/bookings', label: 'Bookings', icon: 'ticket' },
      { to: '/admin/kitchen', label: 'Kitchen & Delivery', icon: 'utensils' },
      { to: '/admin/events', label: 'Events & Live Shows', icon: 'partyPopper' },
      { to: '/admin/tickets/validate', label: 'QR & Desk Verify', icon: 'qrCode' },
    ],
  },
  {
    heading: 'Sales',
    items: [
      { to: '/admin/payments', label: 'Payments (MOCK)', icon: 'creditCard' },
      { to: '/admin/refunds', label: 'Refunds (MOCK)', icon: 'refreshCw' },
      { to: '/admin/coupons', label: 'Coupons', icon: 'tag' },
      { to: '/admin/reviews', label: 'Reviews', icon: 'star' },
    ],
  },
  {
    heading: 'Monitoring',
    items: [
      { to: '/admin/users', label: 'Users & Roles', icon: 'users' },
      { to: '/admin/audit-logs', label: 'Audit Logs', icon: 'shield' },
      { to: '/admin/reports', label: 'Reports & Export', icon: 'barChart' },
      { to: '/admin/notifications', label: 'Notifications & WhatsApp', icon: 'bell' },
      { to: '/admin/support', label: 'Support Tickets', icon: 'info' },
      { to: '/admin/settings', label: 'System Settings', icon: 'sliders' },
    ],
  },
]

function AdminNavList({ onNavigate }: { onNavigate?: () => void }) {
  return (
    <nav aria-label="Admin sidebar navigation" className="space-y-5">
      {ADMIN_NAV_GROUPS.map((group) => (
        <div key={group.heading} className="space-y-1">
          <p className="px-3 text-[11px] font-bold uppercase tracking-wider text-text-muted">
            {group.heading}
          </p>
          <ul className="space-y-1">
            {group.items.map((item) => (
              <li key={item.to}>
                <NavLink
                  to={item.to}
                  onClick={onNavigate}
                  className={({ isActive }) =>
                    cn(
                      'flex items-center justify-between gap-2 rounded-xl px-3 py-2 text-sm font-medium transition-colors',
                      isActive
                        ? 'bg-crimson text-text-inverse shadow-xs'
                        : 'text-text-primary hover:bg-surface-subtle',
                    )
                  }
                >
                  <span className="flex min-w-0 items-center gap-2.5">
                    <AppIcon name={item.icon} size={15} />
                    <span className="truncate">{item.label}</span>
                  </span>
                  {item.badge && (
                    <span className="shrink-0 rounded bg-canvas/80 px-1.5 py-0.5 text-[10px] font-semibold text-text-muted">
                      {item.badge}
                    </span>
                  )}
                </NavLink>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </nav>
  )
}

export function AdminLayout() {
  const { user, logout } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [moduleFilter, setModuleFilter] = useState('')

  const currentEntry = ADMIN_ROUTE_TABLE.find((entry) => entry.path === location.pathname)
  const currentTitle = currentEntry?.title ?? 'Module'

  const filteredModules = moduleFilter.trim()
    ? ADMIN_NAV_GROUPS.flatMap((g) => g.items).filter((item) =>
        item.label.toLowerCase().includes(moduleFilter.trim().toLowerCase()),
      )
    : []

  return (
    <div className="flex min-h-screen flex-col overflow-x-hidden bg-canvas text-text-primary">
      <a
        href="#admin-main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded-lg focus:bg-crimson focus:px-3 focus:py-2 focus:text-xs focus:font-semibold focus:text-text-inverse"
      >
        Skip to admin content
      </a>

      <header className="safe-top sticky top-0 z-40 border-b border-border bg-slate-header text-text-inverse">
        <div className="flex min-h-14 flex-wrap items-center justify-between gap-2 px-3 py-2 sm:px-4">
          <div className="flex items-center gap-2.5">
            <button
              type="button"
              onClick={() => setMobileMenuOpen(true)}
              aria-label="Open admin navigation"
              aria-expanded={mobileMenuOpen}
              className="inline-flex items-center gap-1.5 rounded-xl bg-slate-hover px-2.5 py-1.5 text-xs font-semibold text-text-inverse md:hidden"
            >
              <AppIcon name="menu" size={15} />
              <span>Menu</span>
            </button>
            <Link
              to="/admin/dashboard"
              aria-label="CinePulse Admin Dashboard"
              className="inline-flex items-center gap-2"
            >
              <BrandLogo compact subtitle="ADMIN CONSOLE" />
            </Link>
          </div>

          <div className="relative hidden max-w-xs flex-1 lg:block">
            <div className="relative flex items-center">
              <AppIcon
                name="search"
                size={14}
                className="pointer-events-none absolute left-3 text-text-inverse/60"
              />
              <input
                type="search"
                value={moduleFilter}
                onChange={(e) => setModuleFilter(e.target.value)}
                placeholder="Jump to admin module…"
                aria-label="Jump to admin module"
                className="w-full rounded-xl border border-white/10 bg-slate-hover/70 py-1.5 pr-3 pl-8 text-xs text-text-inverse placeholder:text-text-inverse/60 focus:border-crimson focus:outline-none"
              />
            </div>
            {filteredModules.length > 0 && (
              <ul className="absolute right-0 left-0 z-50 mt-1.5 max-h-60 overflow-y-auto rounded-xl border border-border bg-surface p-1 text-text-primary shadow-[var(--shadow-elevated)]">
                {filteredModules.map((m) => (
                  <li key={m.to}>
                    <button
                      type="button"
                      onClick={() => {
                        setModuleFilter('')
                        navigate(m.to)
                      }}
                      className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs font-medium hover:bg-surface-subtle"
                    >
                      <AppIcon name={m.icon} size={14} className="text-crimson" />
                      <span>{m.label}</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>

          <div className="flex items-center gap-2 sm:gap-3">
            <ThemeSelector compact />
            <Link
              to="/admin/notifications"
              aria-label="Notification & WhatsApp Monitor"
              className="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-slate-hover/80 text-text-inverse hover:bg-slate-hover"
            >
              <AppIcon name="bell" size={15} />
            </Link>
            <Link
              to="/"
              className="rounded-xl px-2.5 py-1.5 text-xs font-medium text-text-inverse/90 hover:bg-slate-hover"
            >
              Customer App
            </Link>
            {user && (
              <span className="hidden items-center gap-1.5 text-xs text-text-inverse/80 sm:inline-flex">
                <span>{user.name}</span>
                <Badge variant="crimson">{user.role}</Badge>
              </span>
            )}
            <button
              type="button"
              onClick={() => void logout(false, { redirectTo: '/admin/login' })}
              className="inline-flex items-center gap-1.5 rounded-xl bg-crimson px-2.5 py-1.5 text-xs font-semibold text-text-inverse hover:bg-crimson-hover sm:px-3"
            >
              <AppIcon name="logOut" size={14} />
              <span>Sign Out</span>
            </button>
          </div>
        </div>
      </header>

      <div className="flex flex-1">
        <aside
          aria-label="Admin sidebar"
          className="hidden w-64 shrink-0 border-r border-border bg-surface p-4 md:block"
        >
          <AdminNavList />
        </aside>

        <main id="admin-main-content" className="min-w-0 flex-1 p-3 sm:p-4 md:p-6">
          <nav aria-label="Breadcrumb" className="mb-4 flex flex-wrap items-center gap-1.5 text-xs text-text-secondary">
            <Link to="/admin/dashboard" className="font-medium hover:text-text-primary">
              Admin
            </Link>
            <span aria-hidden="true">/</span>
            <span className="font-semibold text-text-primary" aria-current="page">
              {currentTitle}
            </span>
          </nav>

          <Outlet />
        </main>
      </div>

      <Drawer
        open={mobileMenuOpen}
        onClose={() => setMobileMenuOpen(false)}
        title="Admin Modules"
      >
        <AdminNavList onNavigate={() => setMobileMenuOpen(false)} />
      </Drawer>
    </div>
  )
}
