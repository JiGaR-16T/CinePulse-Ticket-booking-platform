import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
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
import { ThemeSelector } from '../components/ui/ThemeSelector'
import { BrandLogo } from '../components/common/BrandLogo'
import { TmdbAttribution } from '../components/common/TmdbAttribution'
import { useMediaQuery } from '../hooks/useMediaQuery'
import { cn } from '../lib/classNames'

function BrandWordmark({ compact = false }: { compact?: boolean }) {
  return (
    <Link to="/" aria-label="CinePulse Home" className="inline-flex shrink-0 items-center">
      <BrandLogo compact={compact} />
    </Link>
  )
}

export function CustomerLayout() {
  const isDesktop = useMediaQuery('(min-width: 768px)')
  const { status, user, logout, hasRole } = useAuth()
  const { selectedCity, openCityModal } = useCity()
  const navigate = useNavigate()
  const location = useLocation()
  const hideBottomNavOnBooking = /^\/(movies\/\d+\/showtimes|shows\/\d+\/seats|checkout\/\d+|payment\/\d+|bookings\/\d+\/(confirmation|ticket)|grab-a-bite)/.test(
    location.pathname,
  )

  const [unreadCount, setUnreadCount] = useState(0)
  const [searchOpen, setSearchOpen] = useState(false)
  const [quantityShow, setQuantityShow] = useState<StartSeatSelectionPayload | null>(null)
  const [isScrolled, setIsScrolled] = useState(false)
  const lastFetchedAtRef = useRef(0)

  useEffect(() => {
    const onScroll = () => {
      setIsScrolled(window.scrollY > 8)
    }
    onScroll()
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => window.removeEventListener('scroll', onScroll)
  }, [])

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
        <header
          className={cn(
            'no-print sticky top-0 z-40 transition-shadow duration-200',
            isScrolled ? 'shadow-[var(--shadow-elevated)]' : 'shadow-sm',
          )}
        >
          <div className="border-b border-white/10 bg-slate-header/95 text-text-inverse backdrop-blur-md">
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

                <ThemeSelector />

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

          <div className="border-b border-white/5 bg-slate-subnav/95 text-text-inverse backdrop-blur-md">
            <nav
              aria-label="Primary navigation"
              className="mx-auto flex h-10 max-w-7xl items-center justify-between px-4"
            >
              <div className="flex items-center gap-4">
                <NavLink to="/" end className={desktopNavLinkClass}>
                  Home
                </NavLink>
                <NavLink to="/movies" className={desktopNavLinkClass}>
                  Movies
                </NavLink>
                <NavLink to="/cinemas" className={desktopNavLinkClass}>
                  Cinemas
                </NavLink>
                <NavLink to="/offers" className={desktopNavLinkClass}>
                  Offers
                </NavLink>
                <NavLink to="/events" className={desktopNavLinkClass}>
                  Events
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
        <header
          className={cn(
            'no-print safe-top sticky top-0 z-40 border-b border-white/10 bg-slate-header/95 text-text-inverse backdrop-blur-md transition-shadow duration-200',
            isScrolled ? 'shadow-[var(--shadow-elevated)]' : 'shadow-sm',
          )}
        >
          <div className="flex h-14 min-w-0 items-center justify-between gap-1.5 px-2.5">
            <BrandWordmark compact />
            <div className="flex min-w-0 shrink items-center gap-1">
              <button
                type="button"
                onClick={openCityModal}
                aria-label="Choose city"
                className="inline-flex h-8 max-w-[92px] min-w-0 items-center gap-1 rounded-lg bg-slate-hover px-2 text-[11px] font-medium text-text-inverse"
              >
                <AppIcon name="mapPin" size={13} className="shrink-0 text-crimson" />
                <span className="truncate">{selectedCity ? selectedCity.name : 'City'}</span>
              </button>
              <button
                type="button"
                onClick={() => setSearchOpen(true)}
                aria-label="Search movies"
                className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-slate-hover text-text-inverse"
              >
                <AppIcon name="search" size={15} />
              </button>
              <ThemeSelector compact />
              {status === 'authenticated' && (
                <Link
                  to="/notifications"
                  aria-label={
                    effectiveUnread > 0
                      ? `Notifications (${effectiveUnread} unread)`
                      : 'Alerts'
                  }
                  className="relative inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-slate-hover text-text-inverse"
                >
                  <AppIcon name="bell" size={15} />
                  {effectiveUnread > 0 && (
                    <span className="absolute -top-1 -right-1 inline-flex h-4 min-w-4 items-center justify-center rounded-full bg-crimson px-1 text-[9px] font-bold text-text-inverse">
                      {effectiveUnread > 9 ? '9+' : effectiveUnread}
                    </span>
                  )}
                </Link>
              )}
              {isAdmin && (
                <Link
                  to="/admin/dashboard"
                  className="inline-flex h-8 shrink-0 items-center rounded-lg bg-crimson px-2 text-[11px] font-semibold text-text-inverse"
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
          'mx-auto w-full max-w-7xl min-w-0 flex-1 px-4 py-6',
          !isDesktop
            ? hideBottomNavOnBooking
              ? 'pb-[calc(1.5rem+env(safe-area-inset-bottom,0px))]'
              : 'pb-[calc(6rem+env(safe-area-inset-bottom,0px))]'
            : 'pb-10',
        )}
      >
        <NotificationSyncContext.Provider value={notificationSyncValue}>
          <Outlet />
        </NotificationSyncContext.Provider>
      </main>

      <footer className="no-print border-t border-border bg-surface py-6 text-center text-xs text-text-secondary">
        <div className="mx-auto flex max-w-7xl flex-col items-center justify-between gap-2 px-4 sm:flex-row">
          <div className="space-y-1 text-center sm:text-left">
            <p>CinePulse — College Project Demo (Stripe test mode, no real money is charged)</p>
            <TmdbAttribution />
          </div>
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

      {!isDesktop && !hideBottomNavOnBooking && (
        <nav
          aria-label="Mobile bottom navigation"
          className="no-print fixed right-3 bottom-[calc(0.75rem+env(safe-area-inset-bottom,0px))] left-3 z-40 flex items-center gap-1 rounded-2xl border border-white/10 bg-slate-header/95 p-1.5 text-text-inverse shadow-[var(--shadow-floating)] backdrop-blur-md"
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
