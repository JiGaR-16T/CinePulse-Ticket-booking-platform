import { useState } from 'react'
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../app/auth-context'
import { Drawer } from '../components/ui/Drawer'
import { cn } from '../lib/classNames'
import { ADMIN_ROUTE_TABLE } from '../routes/routeTable'

interface AdminNavGroup {
  heading: string
  items: ReadonlyArray<{ to: string; label: string; badge?: string }>
}

const ADMIN_NAV_GROUPS: readonly AdminNavGroup[] = [
  {
    heading: 'Overview',
    items: [{ to: '/admin/dashboard', label: 'Dashboard' }],
  },
  {
    heading: 'Catalog',
    items: [
      { to: '/admin/cities', label: 'Cities' },
      { to: '/admin/metadata', label: 'Genres, Langs & Formats' },
      { to: '/admin/movies', label: 'Movies & Cast' },
      { to: '/admin/theaters', label: 'Theatres' },
      { to: '/admin/screens', label: 'Screens' },
      { to: '/admin/seats', label: 'Seats & Categories' },
    ],
  },
  {
    heading: 'Operations',
    items: [
      { to: '/admin/shows', label: 'Shows & Pricing' },
      { to: '/admin/bookings', label: 'Bookings' },
      { to: '/admin/tickets/validate', label: 'QR & Desk Verify' },
    ],
  },
  {
    heading: 'Sales',
    items: [
      { to: '/admin/payments', label: 'Payments (MOCK)' },
      { to: '/admin/refunds', label: 'Refunds (MOCK)' },
      { to: '/admin/coupons', label: 'Coupons' },
      { to: '/admin/reviews', label: 'Reviews' },
    ],
  },
  {
    heading: 'Monitoring',
    items: [
      { to: '/admin/users', label: 'Users & Roles' },
      { to: '/admin/audit-logs', label: 'Audit Logs' },
      { to: '/admin/reports', label: 'Reports & Export' },
      { to: '/admin/notifications', label: 'Notifications & WhatsApp' },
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
                      'flex items-center justify-between gap-2 rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                      isActive
                        ? 'bg-crimson text-text-inverse'
                        : 'text-text-primary hover:bg-surface-subtle',
                    )
                  }
                >
                  <span className="truncate">{item.label}</span>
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
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)

  const currentEntry = ADMIN_ROUTE_TABLE.find((entry) => entry.path === location.pathname)
  const currentTitle = currentEntry?.title ?? 'Module'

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
              className="rounded-lg bg-slate-hover px-2.5 py-1.5 text-xs font-semibold text-text-inverse md:hidden"
            >
              Menu
            </button>
            <Link
              to="/admin/dashboard"
              className="text-sm font-bold tracking-tight sm:text-base"
            >
              CinePulse Admin
            </Link>
          </div>

          <div className="flex items-center gap-2 sm:gap-3">
            <Link
              to="/"
              className="rounded-lg px-2 py-1.5 text-xs font-medium text-text-inverse/90 hover:bg-slate-hover"
            >
              Customer App
            </Link>
            {user && (
              <span className="hidden text-xs text-text-inverse/80 sm:inline">
                {user.name} ({user.role})
              </span>
            )}
            <button
              type="button"
              onClick={() => void logout(false, { redirectTo: '/admin/login' })}
              className="rounded-lg bg-crimson px-2.5 py-1.5 text-xs font-semibold text-text-inverse hover:bg-crimson-hover sm:px-3"
            >
              Sign Out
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
