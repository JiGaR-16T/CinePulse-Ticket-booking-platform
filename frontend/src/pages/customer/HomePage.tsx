import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { filterMovies, getMovieDetail, getMyBookings } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useCity } from '../../app/city-context'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { EventsAndFnbSection } from '../../features/discovery/EventsAndFnbSection'
import { MovieGrid, MovieGridSkeleton } from '../../features/discovery/MovieGrid'
import { getMovieStoryline } from '../../data/movieDescriptions'
import { PosterImage } from '../../features/discovery/PosterImage'
import { QuickViewModal } from '../../features/discovery/QuickViewModal'
import { RatingBadge } from '../../features/discovery/RatingBadge'
import { TrailerButton } from '../../features/discovery/TrailerButton'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { formatDuration } from '../../lib/format'
import { isLowResPoster, sortMoviesByPosterQuality } from '../../lib/posterQuality'
import { useWatchlist } from '../../lib/watchlist'
import type { BookingSummaryDto, MovieCardDto, PageResponse } from '../../types'

const PREFERRED_HERO_TITLES = [
  'street fighter',
  "harry potter and the sorcerer's stone",
  'prahaar: the untold story of ujjwal nikam',
  'mirzapur',
  'aashiqui 2',
  'spider-man: brand new day',
  'ramayana',
] as const

interface HomeDiscoveryData {
  nowShowing: PageResponse<MovieCardDto>
  comingSoon: PageResponse<MovieCardDto>
}

function hasSharpHeroBackdrop(movie: MovieCardDto): boolean {
  const imageUrl = movie.backdropUrl || movie.posterUrl
  if (!imageUrl) return false
  return !isLowResPoster(imageUrl)
}

function getReleaseCountdownLabel(releaseDate: string): string {
  const target = new Date(`${releaseDate}T00:00:00`)
  if (Number.isNaN(target.getTime())) return 'Releasing soon'
  const diffDays = Math.ceil((target.getTime() - Date.now()) / (1000 * 60 * 60 * 24))
  if (diffDays <= 0) return 'Out now'
  if (diffDays === 1) return 'Opens tomorrow'
  return `Opens in ${diffDays}d`
}

export function HomePage() {
  const navigate = useNavigate()
  const { status: authStatus } = useAuth()
  const { selectedCity, openCityModal } = useCity()
  const { showToast } = useToast()
  const { isSaved, toggle: toggleWatchlist } = useWatchlist()

  const [heroIndex, setHeroIndex] = useState(0)
  const [heroPaused, setHeroPaused] = useState(false)
  const [holdDismissed, setHoldDismissed] = useState(false)
  const [activeHold, setActiveHold] = useState<BookingSummaryDto | null>(null)
  const [heroQuickViewMovie, setHeroQuickViewMovie] = useState<MovieCardDto | null>(null)
  const [heroTrailerOpen, setHeroTrailerOpen] = useState(false)
  const heroDragStartRef = useRef<{ x: number; y: number } | null>(null)
  const [heroDescriptions, setHeroDescriptions] = useState<Record<number, string>>({})

  useEffect(() => {
    if (authStatus !== 'authenticated') {
      return
    }
    const controller = new AbortController()
    getMyBookings({ tab: 'UPCOMING', page: 0, size: 5 }, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setActiveHold(res.content.find((b) => b.status === 'HOLD') ?? null)
        }
      })
      .catch(() => {
        // Non-blocking drop-off recovery lookup
      })
    return () => controller.abort()
  }, [authStatus])

  const visibleHold = authStatus === 'authenticated' ? activeHold : null

  useEffect(() => {
    if (!selectedCity) {
      openCityModal()
    }
  }, [selectedCity, openCityModal])

  const loadHome = useCallback(
    async (signal: AbortSignal): Promise<HomeDiscoveryData> => {
      const cityId = selectedCity?.id
      const fetchAll = async (status: 'NOW_SHOWING' | 'COMING_SOON', sort: 'POPULARITY' | 'RELEASE_DESC') => {
        const first = await filterMovies({ cityId, status, page: 0, size: 24, sort }, signal)
        if (first.totalPages <= 1) return first
        const restPages = Array.from({ length: first.totalPages - 1 }, (_, idx) =>
          filterMovies({ cityId, status, page: idx + 1, size: 24, sort }, signal),
        )
        const rest = await Promise.all(restPages)
        return {
          ...first,
          content: [first.content, ...rest.map((r) => r.content)].flat(),
          totalPages: 1,
          last: true,
        }
      }
      const [nowShowing, comingSoon] = await Promise.all([
        fetchAll('NOW_SHOWING', 'POPULARITY'),
        fetchAll('COMING_SOON', 'RELEASE_DESC'),
      ])
      return { nowShowing, comingSoon }
    },
    [selectedCity],
  )

  const { data, error, loading, refetch } = useAsync<HomeDiscoveryData>(
    loadHome,
    [selectedCity?.id],
    { enabled: Boolean(selectedCity) },
  )

  const todayIso = useMemo(() => {
    const now = new Date()
    const y = now.getFullYear()
    const m = String(now.getMonth() + 1).padStart(2, '0')
    const d = String(now.getDate()).padStart(2, '0')
    return `${y}-${m}-${d}`
  }, [])

  const comingSoonList = data?.comingSoon.content
  const nowShowingList = data?.nowShowing.content

  const sortedComingSoon = useMemo(() => {
    const byId = new Map<number, MovieCardDto>()
    for (const m of comingSoonList ?? []) {
      byId.set(m.id, m)
    }
    for (const m of nowShowingList ?? []) {
      if (m.derivedStatus === 'COMING_SOON' || (m.releaseDate && m.releaseDate > todayIso)) {
        byId.set(m.id, m)
      }
    }
    return sortMoviesByPosterQuality(Array.from(byId.values()))
  }, [comingSoonList, nowShowingList, todayIso])

  const soonUpMovies = useMemo(
    () => sortedComingSoon.slice(0, 6),
    [sortedComingSoon],
  )

  const sortedNowShowing = useMemo(() => {
    const comingSoonIds = new Set(sortedComingSoon.map((m) => m.id))
    const filtered = (nowShowingList ?? []).filter(
      (m) =>
        m.derivedStatus !== 'COMING_SOON' &&
        !comingSoonIds.has(m.id) &&
        (!m.releaseDate || m.releaseDate <= todayIso),
    )
    return sortMoviesByPosterQuality(filtered)
  }, [nowShowingList, sortedComingSoon, todayIso])

  const featuredMovies = useMemo(() => {
    const all = data?.nowShowing.content ?? []
    const preferred = PREFERRED_HERO_TITLES
      .map((title) => all.find((m) => m.title.trim().toLowerCase() === title))
      .filter((m): m is MovieCardDto => Boolean(m))
    if (preferred.length > 0) {
      return preferred
    }
    const sharp = all.filter(hasSharpHeroBackdrop)
    return (sharp.length > 0 ? sharp : all).slice(0, 7)
  }, [data?.nowShowing.content])
  const trendingMovies = useMemo(
    () => sortedNowShowing.slice(0, 6),
    [sortedNowShowing],
  )
  const editorialPicks = useMemo(
    () =>
      [...sortedNowShowing]
        .sort((a, b) => (b.rating ?? 0) - (a.rating ?? 0))
        .slice(0, 4),
    [sortedNowShowing],
  )

  const nextHero = useCallback(() => {
    if (featuredMovies.length <= 1) return
    setHeroIndex((prev) => (prev + 1) % featuredMovies.length)
  }, [featuredMovies.length])

  const prevHero = useCallback(() => {
    if (featuredMovies.length <= 1) return
    setHeroIndex((prev) => (prev - 1 + featuredMovies.length) % featuredMovies.length)
  }, [featuredMovies.length])

  const isHeroAutoAdvancePaused = heroPaused || heroTrailerOpen || Boolean(heroQuickViewMovie)
  useEffect(() => {
    if (featuredMovies.length <= 1 || isHeroAutoAdvancePaused) return
    const timer = window.setInterval(() => {
      setHeroIndex((prev) => (prev + 1) % featuredMovies.length)
    }, 5500)
    return () => window.clearInterval(timer)
  }, [featuredMovies.length, isHeroAutoAdvancePaused])

  useEffect(() => {
    if (featuredMovies.length <= 1) return
    const onKeyDown = (e: KeyboardEvent) => {
      if (heroTrailerOpen || heroQuickViewMovie) return
      const target = e.target as HTMLElement | null
      const tag = target?.tagName
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target?.isContentEditable) {
        return
      }
      if (e.key === 'ArrowRight') {
        e.preventDefault()
        nextHero()
      } else if (e.key === 'ArrowLeft') {
        e.preventDefault()
        prevHero()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [featuredMovies.length, heroTrailerOpen, heroQuickViewMovie, nextHero, prevHero])

  const safeHeroIdx = featuredMovies.length > 0 ? heroIndex % featuredMovies.length : 0
  const activeFeatured = featuredMovies[safeHeroIdx]

  useEffect(() => {
    if (!activeFeatured || activeFeatured.description || heroDescriptions[activeFeatured.id]) {
      return
    }
    const controller = new AbortController()
    getMovieDetail(activeFeatured.id, selectedCity?.id, controller.signal)
      .then((detail) => {
        if (!controller.signal.aborted && detail.description) {
          setHeroDescriptions((prev) => ({
            ...prev,
            [activeFeatured.id]: detail.description as string,
          }))
        }
      })
      .catch(() => {
        // Non-blocking fallback when backend list DTO doesn't include description yet
      })
    return () => controller.abort()
  }, [activeFeatured, heroDescriptions, selectedCity?.id])

  const activeHeroDescription = activeFeatured
    ? getMovieStoryline(
      activeFeatured.title,
      activeFeatured.description || heroDescriptions[activeFeatured.id],
    )
    : null

  if (!selectedCity) {
    return (
      <div className="py-10">
        <EmptyState
          title="Choose your city to start booking"
          description="Select a city so we can show Now Showing films, upcoming releases, and local cinemas."
          action={<Button onClick={openCityModal}>Select City</Button>}
        />
      </div>
    )
  }

  return (
    <div className="space-y-10 pb-16 md:pb-4">
      {/* Full-bleed Cinematic Hero Carousel (Cine-Perspective-3D inspired) */}
      <section
        aria-label="Featured releases"
        onMouseEnter={() => setHeroPaused(true)}
        onMouseLeave={() => setHeroPaused(false)}
        onFocusCapture={() => setHeroPaused(true)}
        onBlurCapture={() => setHeroPaused(false)}
        onPointerDown={(e) => {
          heroDragStartRef.current = { x: e.clientX, y: e.clientY }
        }}
        onPointerUp={(e) => {
          const start = heroDragStartRef.current
          heroDragStartRef.current = null
          if (!start) return
          const dx = e.clientX - start.x
          const dy = e.clientY - start.y
          if (Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy)) {
            if (dx < 0) nextHero()
            else prevHero()
          }
        }}
        onPointerCancel={() => {
          heroDragStartRef.current = null
        }}
        className="relative left-1/2 -mt-6 w-screen -translate-x-1/2 touch-pan-y select-none"
      >
        {loading ? (
          <Skeleton className="h-[74vh] min-h-[480px] w-full rounded-none" />
        ) : activeFeatured ? (
          <div className="relative flex min-h-[min(76vh,540px)] flex-col justify-end overflow-hidden bg-[#08080c] text-white sm:min-h-[min(82vh,580px)]">
            {(activeFeatured.backdropUrl || activeFeatured.posterUrl) && (
              <img
                key={activeFeatured.id}
                src={activeFeatured.backdropUrl || activeFeatured.posterUrl || undefined}
                alt=""
                aria-hidden="true"
                className={cn(
                  'pointer-events-none absolute inset-0 h-full w-full object-cover object-[center_18%] animate-cp-kenburns transition-opacity duration-700',
                  !activeFeatured.backdropUrl && 'scale-110 blur-xl opacity-55',
                )}
              />
            )}
            <div aria-hidden="true" className="cp-hero-vignette pointer-events-none absolute inset-0" />

            <div className="relative z-10 mx-auto flex w-full max-w-7xl flex-col gap-6 px-4 pb-8 pt-20 sm:px-6 sm:pb-10 sm:pt-24 lg:px-8">
              <div className="flex flex-col justify-between gap-6 md:flex-row md:items-end">
                <div className="max-w-2xl space-y-4">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="inline-flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-[0.2em] text-[#ff4d5e]">
                      <AppIcon name="sparkles" size={13} />
                      <span>Now Showing in {selectedCity.name}</span>
                    </span>
                  </div>

                  <h1 className="font-display text-4xl font-black leading-[0.98] tracking-tight text-white drop-shadow-[0_6px_30px_rgba(0,0,0,0.6)] sm:text-5xl lg:text-6xl">
                    {activeFeatured.title}
                  </h1>

                  <div className="flex flex-wrap items-center gap-2.5 text-sm text-white/85">
                    <RatingBadge rating={activeFeatured.rating} votesCount={activeFeatured.votesCount} />
                    {activeFeatured.certification && (
                      <span className="rounded-md border border-white/15 bg-white/10 px-2 py-0.5 text-xs font-semibold text-white">
                        {activeFeatured.certification}
                      </span>
                    )}
                    <span className="font-medium text-white/85">
                      {formatDuration(activeFeatured.durationMinutes)}
                    </span>
                    {activeFeatured.genres.length > 0 && (
                      <span className="rounded-md border border-white/15 bg-white/10 px-2.5 py-0.5 text-xs font-semibold text-white/90">
                        {activeFeatured.genres.slice(0, 3).join(' · ')}
                      </span>
                    )}
                  </div>

                  {activeHeroDescription && (
                    <p className="line-clamp-4 max-w-xl text-sm leading-relaxed text-white/80 sm:text-base">
                      {activeHeroDescription}
                    </p>
                  )}

                  <div className="flex flex-wrap items-center gap-3 pt-2">
                    <Link
                      to={`/movies/${activeFeatured.id}`}
                      className="inline-flex min-h-11 items-center gap-2 rounded-xl bg-crimson px-6 py-2.5 text-sm font-bold text-white shadow-lg transition-transform hover:scale-[1.02] hover:bg-crimson-hover"
                    >
                      <AppIcon name="play" size={16} />
                      <span>Book Now</span>
                    </Link>
                    <button
                      type="button"
                      onClick={() => setHeroQuickViewMovie(activeFeatured)}
                      className="inline-flex min-h-11 items-center gap-2 rounded-xl border border-white/20 bg-white/10 px-5 py-2.5 text-sm font-semibold text-white backdrop-blur-md transition-colors hover:bg-white/20"
                    >
                      <AppIcon name="info" size={16} />
                      <span>More Info</span>
                    </button>
                    <TrailerButton
                      movieTitle={activeFeatured.title}
                      trailerWatchUrl={activeFeatured.trailerWatchUrl}
                      trailerSearchUrl={activeFeatured.trailerSearchUrl}
                      variant="ghost"
                      className="min-h-11 rounded-xl border border-white/20 bg-black/35 px-4 py-2.5 text-sm font-semibold text-white backdrop-blur-md hover:bg-white/15"
                      onModalOpenChange={setHeroTrailerOpen}
                    />
                  </div>
                </div>

                <div className="flex flex-col items-start gap-4 self-start md:items-end md:self-end">
                  <div
                    onClick={() => navigate(`/movies/${activeFeatured.id}`)}
                    className="hidden w-48 shrink-0 cursor-pointer transition-transform duration-300 hover:scale-[1.03] md:block lg:w-64 xl:w-72"
                  >
                    <PosterImage
                      src={activeFeatured.posterUrl}
                      title={activeFeatured.title}
                      alt={`${activeFeatured.title} poster`}
                      aspect="poster"
                      isDemo={activeFeatured.metadataSource === 'DEMO'}
                      className="rounded-2xl shadow-[0_24px_60px_rgba(0,0,0,0.75)] ring-1 ring-white/20"
                    />
                  </div>

                  {featuredMovies.length > 1 && (
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        aria-label="Previous featured movie"
                        onClick={prevHero}
                        className="inline-flex h-8 w-8 items-center justify-center rounded-full border border-white/20 bg-black/35 text-sm font-bold text-white backdrop-blur-md transition-colors hover:bg-white/20"
                      >
                        ‹
                      </button>
                      <div className="flex items-center gap-1.5">
                        {featuredMovies.map((item, idx) => (
                          <button
                            key={item.id}
                            type="button"
                            aria-label={`Slide ${idx + 1}: ${item.title}`}
                            aria-pressed={idx === safeHeroIdx}
                            onClick={() => setHeroIndex(idx)}
                            className={`h-1 rounded-full transition-all duration-300 ${idx === safeHeroIdx
                              ? 'w-10 bg-crimson'
                              : 'w-7 bg-white/25 hover:bg-white/60'
                              }`}
                          />
                        ))}
                      </div>
                      <button
                        type="button"
                        aria-label="Next featured movie"
                        onClick={nextHero}
                        className="inline-flex h-8 w-8 items-center justify-center rounded-full border border-white/20 bg-black/35 text-sm font-bold text-white backdrop-blur-md transition-colors hover:bg-white/20"
                      >
                        ›
                      </button>
                    </div>
                  )}
                </div>
              </div>
            </div>
          </div>
        ) : null}
      </section>

      {/* Horizontal Category Shortcut Strip */}
      <nav
        aria-label="Quick categories"
        className="no-scrollbar flex items-center gap-2.5 overflow-x-auto pb-1"
      >
        <Link
          to="/movies?status=NOW_SHOWING"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="film" size={14} className="text-crimson" />
          <span>Movies</span>
        </Link>
        <Link
          to="/movies?status=COMING_SOON"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="calendar" size={14} className="text-crimson" />
          <span>Coming Soon</span>
        </Link>
        <Link
          to="/cinemas"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="building" size={14} className="text-crimson" />
          <span>Cinemas</span>
        </Link>
        <Link
          to="/offers"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="tag" size={14} className="text-crimson" />
          <span>Offers</span>
        </Link>
        <Link
          to="/events"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="partyPopper" size={14} className="text-crimson" />
          <span>Events</span>
        </Link>
        <a
          href="#demo-fnb"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="utensils" size={14} className="text-crimson" />
          <span>Food &amp; Drinks</span>
        </a>
      </nav>

      {/* Drop-Off Recovery Card for Active HOLD */}
      {visibleHold && !holdDismissed && (
        <section aria-label="Pick up where you left off">
          <Card className="border-crimson/30 bg-crimson-soft/50">
            <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
              <div className="space-y-1">
                <div className="flex items-center gap-2">
                  <Badge variant="warning">Active Seat Hold</Badge>
                  <span className="text-xs font-semibold text-text-secondary">
                    Pick Up Where You Left Off
                  </span>
                </div>
                <h2 className="font-display text-base font-bold text-text-primary">
                  {visibleHold.movieTitle}
                </h2>
                <p className="text-xs text-text-secondary">
                  {visibleHold.theaterName} · {visibleHold.localDate} · {visibleHold.localTime} ·{' '}
                  {visibleHold.seatCount} ticket{visibleHold.seatCount === 1 ? '' : 's'}
                </p>
              </div>
              <div className="flex items-center gap-2">
                <Link
                  to={`/checkout/${visibleHold.bookingId}`}
                  className="inline-flex min-h-10 items-center gap-1.5 rounded-xl bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
                >
                  <span>Resume Booking</span>
                  <AppIcon name="arrowRight" size={15} />
                </Link>
                <button
                  type="button"
                  onClick={() => setHoldDismissed(true)}
                  aria-label="Dismiss active hold reminder"
                  className="inline-flex h-10 w-10 items-center justify-center rounded-xl border border-border bg-surface text-text-secondary hover:bg-surface-subtle"
                >
                  <AppIcon name="x" size={16} />
                </button>
              </div>
            </div>
          </Card>
        </section>
      )}

      {/* Trending This Week Strip */}
      {trendingMovies.length > 0 && (
        <section aria-label="Trending This Week" className="space-y-3">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <AppIcon name="flame" size={18} className="text-crimson" />
              <h2 className="font-display text-lg font-bold text-text-primary">
                Trending This Week
              </h2>
            </div>
            <Link
              to="/movies?sort=POPULARITY"
              className="text-xs font-semibold text-crimson hover:underline"
            >
              View Ranking ›
            </Link>
          </div>
          <div className="no-scrollbar flex gap-3 overflow-x-auto pb-2">
            {trendingMovies.map((movie, idx) => (
              <button
                key={movie.id}
                type="button"
                onClick={() => navigate(`/movies/${movie.id}`)}
                className="group flex w-56 shrink-0 items-center gap-3 rounded-2xl border border-border bg-surface p-2.5 text-left shadow-xs transition-all hover:border-crimson/40 hover:shadow-md"
              >
                <span className="font-display w-7 shrink-0 text-center text-2xl font-extrabold text-crimson/80">
                  {String(idx + 1).padStart(2, '0')}
                </span>
                <PosterImage
                  src={movie.posterUrl}
                  title={movie.title}
                  aspect="poster"
                  className="h-16 w-11 shrink-0 rounded-lg"
                />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-xs font-bold text-text-primary group-hover:text-crimson">
                    {movie.title}
                  </p>
                  <p className="mt-0.5 truncate text-[11px] text-text-secondary">
                    {movie.genres.slice(0, 2).join(' · ') || formatDuration(movie.durationMinutes)}
                  </p>
                  {movie.rating !== null && (
                    <p className="mt-1 text-[11px] font-semibold text-text-muted">
                      ★ {movie.rating.toFixed(1)}
                    </p>
                  )}
                </div>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Now Showing Grid */}
      <section aria-label="Now Showing" className="space-y-4">
        <div className="flex items-center justify-between gap-2">
          <h2 className="font-display text-xl font-bold text-text-primary">
            Now Showing in {selectedCity.name}
          </h2>
          <Link
            to="/movies?status=NOW_SHOWING"
            className="text-sm font-semibold text-crimson hover:underline"
          >
            See All ›
          </Link>
        </div>

        {loading ? (
          <MovieGridSkeleton count={10} columns="home" />
        ) : error ? (
          <ErrorState
            title="Unable to load movies right now"
            error={error}
            onRetry={refetch}
          />
        ) : data && data.nowShowing.content.length === 0 ? (
          <EmptyState
            title={`No movies currently scheduled in ${selectedCity.name}`}
            description="Check upcoming releases or switch to another city."
            action={
              <div className="flex flex-wrap justify-center gap-3">
                <Button variant="secondary" onClick={openCityModal}>
                  Change City
                </Button>
                <Link
                  to="/movies?status=COMING_SOON"
                  className="inline-flex items-center rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
                >
                  View Coming Soon
                </Link>
              </div>
            }
          />
        ) : data ? (
          <MovieGrid
            movies={sortedNowShowing}
            cityName={selectedCity.name}
            columns="home"
          />
        ) : null}
      </section>

      {/* Soon Up (6 upcoming releases above Critics & Audience Standouts, styled like Editorial Pick) */}
      {soonUpMovies.length > 0 && (
        <section
          aria-label="Soon Up"
          className="rounded-3xl border border-border bg-surface p-6 shadow-[var(--shadow-card)] md:p-8"
        >
          <div className="flex flex-wrap items-end justify-between gap-4">
            <div>
              <Badge variant="crimson">Coming Soon</Badge>
              <h2 className="font-display mt-2 text-xl font-bold text-text-primary">
                Soon Up
              </h2>
              <p className="mt-1 text-xs text-text-secondary">
                Next up in {selectedCity.name} — upcoming releases hitting theatres soon.
              </p>
            </div>
            <Link
              to="/movies?status=COMING_SOON"
              className="rounded-full border border-border bg-surface-subtle px-3 py-1.5 text-xs font-semibold text-text-primary transition-colors hover:border-crimson/40 hover:text-crimson"
            >
              See All Coming Soon ›
            </Link>
          </div>

          <div className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {soonUpMovies.map((movie, idx) => (
              <button
                key={movie.id}
                type="button"
                onClick={() => navigate(`/movies/${movie.id}`)}
                className="group flex items-stretch overflow-hidden rounded-2xl border border-border bg-canvas text-left transition-all hover:border-crimson/40 hover:shadow-md"
              >
                <div className="hidden w-8 shrink-0 items-center justify-center bg-slate-header text-[10px] font-bold tracking-widest text-text-inverse/80 uppercase sm:flex">
                  <span className="-rotate-90 whitespace-nowrap">Soon 0{idx + 1}</span>
                </div>
                <PosterImage
                  src={movie.posterUrl}
                  title={movie.title}
                  aspect="poster"
                  className="w-20 shrink-0"
                />
                <div className="flex min-w-0 flex-1 flex-col justify-between p-3">
                  <div>
                    <h3 className="font-display line-clamp-2 text-sm font-bold text-text-primary group-hover:text-crimson">
                      {movie.title}
                    </h3>
                    <p className="mt-1 line-clamp-1 text-[11px] text-text-secondary">
                      {movie.genres.join(', ') || 'Upcoming Release'}
                    </p>
                  </div>
                  <div className="flex items-center justify-between text-[11px] font-semibold text-text-muted">
                    <span className="text-crimson">{getReleaseCountdownLabel(movie.releaseDate)}</span>
                    <span>{formatDuration(movie.durationMinutes)}</span>
                  </div>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Curated Editorial Pick & Mood Discovery */}
      {editorialPicks.length > 0 && (
        <section
          aria-label="Editorial picks and mood discovery"
          className="rounded-3xl border border-border bg-surface p-6 shadow-[var(--shadow-card)] md:p-8"
        >
          <div className="flex flex-wrap items-end justify-between gap-4">
            <div>
              <Badge variant="crimson">Editorial Pick</Badge>
              <h2 className="font-display mt-2 text-xl font-bold text-text-primary">
                Critics &amp; Audience Standouts
              </h2>
              <p className="mt-1 text-xs text-text-secondary">
                Handpicked top-rated titles and mood shortcuts in {selectedCity.name}.
              </p>
            </div>
            <div className="flex flex-wrap gap-2">
              {[
                { label: 'Top Rated', to: '/movies?sort=RATING_DESC' },
                { label: 'New Releases', to: '/movies?sort=RELEASE_DESC' },
                { label: 'All Formats', to: '/movies?status=ALL' },
              ].map((mood) => (
                <Link
                  key={mood.label}
                  to={mood.to}
                  className="rounded-full border border-border bg-surface-subtle px-3 py-1.5 text-xs font-semibold text-text-primary transition-colors hover:border-crimson/40 hover:text-crimson"
                >
                  {mood.label}
                </Link>
              ))}
            </div>
          </div>

          <div className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {editorialPicks.map((movie, idx) => (
              <button
                key={movie.id}
                type="button"
                onClick={() => navigate(`/movies/${movie.id}`)}
                className="group flex items-stretch overflow-hidden rounded-2xl border border-border bg-canvas text-left transition-all hover:border-crimson/40 hover:shadow-md"
              >
                <div className="hidden w-8 shrink-0 items-center justify-center bg-slate-header text-[10px] font-bold tracking-widest text-text-inverse/80 uppercase sm:flex">
                  <span className="-rotate-90 whitespace-nowrap">Pick 0{idx + 1}</span>
                </div>
                <PosterImage
                  src={movie.posterUrl}
                  title={movie.title}
                  aspect="poster"
                  className="w-20 shrink-0"
                />
                <div className="flex min-w-0 flex-1 flex-col justify-between p-3">
                  <div>
                    <h3 className="font-display line-clamp-2 text-sm font-bold text-text-primary group-hover:text-crimson">
                      {movie.title}
                    </h3>
                    <p className="mt-1 line-clamp-1 text-[11px] text-text-secondary">
                      {movie.genres.join(', ') || 'Cinema Feature'}
                    </p>
                  </div>
                  <div className="flex items-center justify-between text-[11px] font-semibold text-text-muted">
                    <span>★ {movie.rating !== null ? movie.rating.toFixed(1) : 'New'}</span>
                    <span>{formatDuration(movie.durationMinutes)}</span>
                  </div>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Browse by Cinemas */}
      <section aria-label="Browse by Cinemas">
        <Card className="flex flex-col items-start justify-between gap-4 bg-slate-subnav text-text-inverse sm:flex-row sm:items-center">
          <div>
            <h2 className="font-display text-lg font-bold">Explore Theatres Near You</h2>
            <p className="mt-1 text-sm text-text-inverse/80">
              View screens, Dolby Atmos venues, and showtimes across {selectedCity.name}.
            </p>
          </div>
          <Link
            to="/cinemas"
            className="inline-flex min-h-11 shrink-0 items-center gap-2 rounded-xl bg-crimson px-5 py-2.5 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            <AppIcon name="building" size={16} />
            <span>Browse by Cinemas</span>
          </Link>
        </Card>
      </section>

      {/* Stand-up Comedy, Live Concerts & Food & Beverages */}
      <EventsAndFnbSection cityName={selectedCity.name} />

      <QuickViewModal
        movie={heroQuickViewMovie}
        open={Boolean(heroQuickViewMovie)}
        onClose={() => setHeroQuickViewMovie(null)}
        cityName={selectedCity.name}
        saved={heroQuickViewMovie ? isSaved(heroQuickViewMovie.id) : false}
        onToggleWatchlist={
          heroQuickViewMovie
            ? () => {
              const added = toggleWatchlist(heroQuickViewMovie.id)
              showToast({
                title: added
                  ? `Saved "${heroQuickViewMovie.title}" to Watchlist`
                  : `Removed "${heroQuickViewMovie.title}" from Watchlist`,
                variant: 'info',
              })
            }
            : undefined
        }
      />
    </div>
  )
}

export default HomePage
