import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom'
import { getMyNotifications } from '../api'
import { useAuth } from '../app/auth-context'
import { useCity } from '../app/city-context'
import { NotificationSyncContext } from '../app/notification-sync'
import { CitySelectorModal } from '../features/discovery/CitySelectorModal'
import { GlobalSearchOverlay } from '../features/discovery/GlobalSearchOverlay'
import { SeatQuantityModal } from '../features/showtimes/SeatQuantityModal'
import {
  navigateToSeatLayout,
  registerSeatQuantityOpener,
  registerSeatSelectionNavigator,
  type StartSeatSelectionPayload,
} from '../features/showtimes/seatSelection'
import { AppIcon } from '../components/ui/AppIcon'
import { useMediaQuery } from '../hooks/useMediaQuery'
import { cn } from '../lib/classNames'

function BrandWordmark() {
  return (
    <Link
      to="/"
      className="inline-flex items-center gap-2 text-lg font-extrabold tracking-tight text-text-inverse"
    >
      <svg
        width="26"
        height="26"
        viewBox="0 0 28 28"
        fill="none"
        aria-hidden="true"
        className="shrink-0 text-crimson"
      >
        <rect width="28" height="28" rx="6" fill="currentColor" />
        <path
          d="M8.5 9.5h11a1 1 0 0 1 1 1v2.2a1.6 1.6 0 0 0 0 2.6v2.2a1 1 0 0 1-1 1h-11a1 1 0 0 1-1-1v-2.2a1.6 1.6 0 0 0 0-2.6V10.5a1 1 0 0 1 1-1Z"
          className="fill-surface"
        />
      </svg>
      <span>CinePulse</span>
    </Link>
  )
}

export function CustomerLayout() {
  const isDesktop = useMediaQuery('(min-width: 768px)')
  const { status, user, logout, hasRole } = useAuth()
  const { selectedCity, openCityModal } = useCity()
  const navigate = useNavigate()

  const [unreadCount, setUnreadCount] = useState(0)
  const [searchOpen, setSearchOpen] = useState(false)
  const [quantityShow, setQuantityShow] = useState<StartSeatSelectionPayload | null>(null)
  const [theme, setTheme] = useState<'light' | 'dark'>(() => {
    if (typeof document === 'undefined') return 'light'
    return document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light'
  })
  const lastFetchedAtRef = useRef(0)

  const toggleTheme = () => {
    const next = theme === 'dark' ? 'light' : 'dark'
    setTheme(next)
    if (typeof document !== 'undefined') {
      if (next === 'dark') {
        document.documentElement.dataset.theme = 'dark'
      } else {
        delete document.documentElement.dataset.theme
      }
    }
    try {
      window.localStorage.setItem('cinepulse.theme', next)
    } catch {
      // Ignore storage failures
    }
  }

  useEffect(() => {
    registerSeatSelectionNavigator((to) => navigate(to))
    registerSeatQuantityOpener((show) => setQuantityShow(show))
    return () => {
      registerSeatSelectionNavigator(null)
      registerSeatQuantityOpener(null)
    }
  }, [navigate])

  const fetchUnreadCount = useCallback(async () => {
    if (status !== 'authenticated') {
      return
    }
    try {
      lastFetchedAtRef.current = Date.now()
      const page = await getMyNotifications({ channel: 'IN_APP', size: 20 })
      const unread = page.content.filter((item) => !item.inAppRead).length
      setUnreadCount(unread)
    } catch {
      // Background unread badge polling stays non-intrusive on transient errors
    }
  }, [status])

  useEffect(() => {
    if (status !== 'authenticated') {
      return
    }
    let timerId: number | undefined

    const startPolling = () => {
      if (timerId !== undefined) window.clearInterval(timerId)
      timerId = window.setInterval(() => {
        if (document.visibilityState !== 'hidden') {
          void fetchUnreadCount()
        }
      }, 60_000)
    }

    const initialTimer = window.setTimeout(() => {
      if (document.visibilityState !== 'hidden') {
        void fetchUnreadCount()
      }
      startPolling()
    }, 0)

    const onVisibilityChange = () => {
      if (document.visibilityState === 'visible') {
        if (Date.now() - lastFetchedAtRef.current >= 60_000) {
          void fetchUnreadCount()
        }
        startPolling()
      } else if (timerId !== undefined) {
        window.clearInterval(timerId)
        timerId = undefined
      }
    }

    document.addEventListener('visibilitychange', onVisibilityChange)
    return () => {
      window.clearTimeout(initialTimer)
      if (timerId !== undefined) window.clearInterval(timerId)
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  }, [status, fetchUnreadCount])

  const effectiveUnread = status === 'authenticated' ? unreadCount : 0
  const decrementUnreadCount = useCallback(() => {
    setUnreadCount((prev) => Math.max(0, prev - 1))
  }, [])
  const notificationSyncValue = useMemo(
    () => ({
      unreadCount: effectiveUnread,
      refreshUnreadCount: fetchUnreadCount,
      decrementUnreadCount,
      setUnreadCount,
    }),
    [effectiveUnread, fetchUnreadCount, decrementUnreadCount],
  )
  const cityLabel = selectedCity ? `${selectedCity.name} ›` : 'Select City ›'
  const isAdmin = hasRole('ADMIN')

  const desktopNavLinkClass = ({ isActive }: { isActive: boolean }) =>
    cn(
      'rounded-md px-2.5 py-1.5 text-sm font-medium transition-colors',
      isActive ? 'text-crimson' : 'text-text-inverse/90 hover:text-text-inverse',
    )

  const mobileTabClass = ({ isActive }: { isActive: boolean }) =>
    cn(
      'flex flex-1 flex-col items-center justify-center rounded-xl py-1.5 text-[11px] font-semibold transition-colors',
      isActive ? 'bg-crimson text-text-inverse' : 'text-text-inverse/80 hover:text-text-inverse',
    )

  return (
    <div className="flex min-h-screen flex-col bg-canvas text-text-primary">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded-lg focus:bg-crimson focus:px-3 focus:py-2 focus:text-xs focus:font-semibold focus:text-text-inverse"
      >
        Skip to content
      </a>

      {isDesktop ? (
        <header className="no-print sticky top-0 z-40 shadow-sm">
          <div className="bg-slate-header text-text-inverse">
            <div className="mx-auto flex h-16 max-w-7xl items-center justify-between gap-4 px-4">
              <div className="flex min-w-0 flex-1 items-center gap-5">
                <BrandWordmark />
                <button
                  type="button"
                  onClick={() => setSearchOpen(true)}
                  aria-label="Search movies and cinemas"
                  className="flex h-10 w-full max-w-md items-center gap-2.5 rounded-xl border border-white/10 bg-surface px-3.5 text-left text-sm text-text-secondary shadow-xs transition-colors hover:bg-surface-subtle"
                >
                  <AppIcon name="search" size={16} className="text-text-muted" />
                  <span className="truncate text-text-muted">
                    Search for Movies, Cinemas, Formats…
                  </span>
                </button>
              </div>

              <div className="flex items-center gap-2.5">
                <button
                  type="button"
                  onClick={openCityModal}
                  aria-label="Choose city"
                  className="inline-flex items-center gap-1.5 rounded-xl bg-slate-hover/80 px-3 py-1.5 text-sm font-medium text-text-inverse transition-colors hover:bg-slate-hover"
                >
                  <AppIcon name="mapPin" size={15} className="text-crimson" />
                  <span>{cityLabel}</span>
                </button>

                <button
                  type="button"
                  onClick={toggleTheme}
                  aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
                  className="inline-flex h-9 w-9 items-center justify-center rounded-xl bg-slate-hover/80 text-text-inverse transition-colors hover:bg-slate-hover"
                >
                  <AppIcon name={theme === 'dark' ? 'sun' : 'moon'} size={16} />
                </button>

                {status === 'authenticated' && (
                  <Link
                    to="/notifications"
                    aria-label={
                      effectiveUnread > 0
                        ? `Notifications (${effectiveUnread} unread)`
                        : 'Notifications'
                    }
                    className="relative inline-flex h-9 items-center gap-1.5 rounded-xl bg-slate-hover/80 px-3 text-xs font-semibold text-text-inverse transition-colors hover:bg-slate-hover"
                  >
                    <AppIcon name="bell" size={15} />
                    <span>Alerts</span>
                    {effectiveUnread > 0 && (
                      <span className="inline-flex min-w-5 items-center justify-center rounded-full bg-crimson px-1.5 py-0.5 text-[11px] font-bold text-text-inverse">
                        {effectiveUnread}
                      </span>
                    )}
                  </Link>
                )}

                {status === 'authenticated' && user ? (
                  <div className="flex items-center gap-2">
                    <Link
                      to="/profile"
                      className="rounded-lg px-2.5 py-1.5 text-sm font-medium text-text-inverse hover:bg-slate-hover"
                    >
                      {user.name}
                    </Link>
                    <button
                      type="button"
                      onClick={() => void logout(false)}
                      className="rounded-lg border border-border/30 px-3 py-1.5 text-xs font-semibold text-text-inverse hover:bg-slate-hover"
                    >
                      Sign Out
                    </button>
                  </div>
                ) : (
                  <Link
                    to="/login"
                    className="rounded-lg bg-crimson px-4 py-2 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
                  >
                    Sign In
                  </Link>
                )}
              </div>
            </div>
          </div>

          <div className="bg-slate-subnav text-text-inverse">
            <nav
              aria-label="Primary navigation"
              className="mx-auto flex h-10 max-w-7xl items-center justify-between px-4"
            >
              <div className="flex items-center gap-4">
                <NavLink to="/movies" className={desktopNavLinkClass}>
                  Movies
                </NavLink>
                <NavLink to="/cinemas" className={desktopNavLinkClass}>
                  Cinemas
                </NavLink>
                <NavLink to="/offers" className={desktopNavLinkClass}>
                  Offers
                </NavLink>
                <NavLink to="/bookings" className={desktopNavLinkClass}>
                  My Bookings
                </NavLink>
                {isAdmin && (
                  <NavLink to="/admin/dashboard" className={desktopNavLinkClass}>
                    Admin
                  </NavLink>
                )}
              </div>
              <div className="flex items-center gap-4 text-xs text-text-inverse/80">
                <NavLink to="/help" className={desktopNavLinkClass}>
                  Help
                </NavLink>
              </div>
            </nav>
          </div>
        </header>
      ) : (
        <header className="no-print safe-top sticky top-0 z-40 bg-slate-header text-text-inverse shadow-sm">
          <div className="flex h-14 items-center justify-between gap-2 px-3">
            <BrandWordmark />
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={openCityModal}
                aria-label="Choose city"
                className="inline-flex items-center gap-1 rounded-lg bg-slate-hover px-2.5 py-1.5 text-xs font-medium text-text-inverse"
              >
                <AppIcon name="mapPin" size={13} className="text-crimson" />
                <span>{cityLabel}</span>
              </button>
              <button
                type="button"
                onClick={() => setSearchOpen(true)}
                aria-label="Search movies"
                className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-slate-hover text-text-inverse"
              >
                <AppIcon name="search" size={15} />
              </button>
              <button
                type="button"
                onClick={toggleTheme}
                aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
                className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-slate-hover text-text-inverse"
              >
                <AppIcon name={theme === 'dark' ? 'sun' : 'moon'} size={15} />
              </button>
              {status === 'authenticated' && (
                <Link
                  to="/notifications"
                  aria-label={
                    effectiveUnread > 0
                      ? `Notifications (${effectiveUnread} unread)`
                      : 'Notifications'
                  }
                  className="relative rounded-md bg-slate-hover px-2 py-1 text-xs font-semibold text-text-inverse"
                >
                  Alerts
                  {effectiveUnread > 0 && (
                    <span className="ml-1 inline-flex min-w-4 items-center justify-center rounded-full bg-crimson px-1 text-[10px] font-bold">
                      {effectiveUnread}
                    </span>
                  )}
                </Link>
              )}
              {isAdmin && (
                <Link
                  to="/admin/dashboard"
                  className="rounded-md bg-crimson px-2 py-1 text-xs font-semibold text-text-inverse"
                >
                  Admin
                </Link>
              )}
            </div>
          </div>
        </header>
      )}

      <main
        id="main-content"
        className={cn(
          'mx-auto w-full max-w-7xl flex-1 px-4 py-6',
          !isDesktop ? 'pb-24' : 'pb-10',
        )}
      >
        <NotificationSyncContext.Provider value={notificationSyncValue}>
          <Outlet />
        </NotificationSyncContext.Provider>
      </main>

      <footer className="no-print border-t border-border bg-surface py-6 text-center text-xs text-text-secondary">
        <div className="mx-auto flex max-w-7xl flex-col items-center justify-between gap-2 px-4 sm:flex-row">
          <p>CinePulse — College Project Demo (All payments &amp; tickets are simulated in MOCK mode)</p>
          <div className="flex items-center gap-4">
            <Link to="/offers" className="hover:text-crimson">
              Offers
            </Link>
            <Link to="/help" className="hover:text-crimson">
              Help
            </Link>
          </div>
        </div>
      </footer>

      {!isDesktop && (
        <nav
          aria-label="Mobile bottom navigation"
          className="no-print safe-bottom fixed right-3 bottom-3 left-3 z-40 flex items-center gap-1 rounded-2xl border border-white/10 bg-slate-header/95 p-1.5 text-text-inverse shadow-[var(--shadow-floating)] backdrop-blur-md"
        >
          <NavLink to="/" end className={mobileTabClass}>
            <AppIcon name="sparkles" size={16} />
            <span className="mt-0.5">Home</span>
          </NavLink>
          <NavLink to="/movies" className={mobileTabClass}>
            <AppIcon name="film" size={16} />
            <span className="mt-0.5">Movies</span>
          </NavLink>
          <NavLink to="/cinemas" className={mobileTabClass}>
            <AppIcon name="building" size={16} />
            <span className="mt-0.5">Cinemas</span>
          </NavLink>
          <NavLink to="/bookings" className={mobileTabClass}>
            <AppIcon name="ticket" size={16} />
            <span className="mt-0.5">Bookings</span>
          </NavLink>
          <NavLink to="/profile" className={mobileTabClass}>
            <AppIcon name="user" size={16} />
            <span className="mt-0.5">Profile</span>
          </NavLink>
        </nav>
      )}

      <CitySelectorModal />
      <GlobalSearchOverlay open={searchOpen} onClose={() => setSearchOpen(false)} />
      <SeatQuantityModal
        open={quantityShow !== null}
        show={quantityShow}
        onClose={() => setQuantityShow(null)}
        onConfirm={(count) => {
          const current = quantityShow
          setQuantityShow(null)
          if (!current) return
          if (current.onSelected) {
            current.onSelected(count)
          } else {
            navigateToSeatLayout(current.showId, count)
          }
        }}
      />
    </div>
  )
}
