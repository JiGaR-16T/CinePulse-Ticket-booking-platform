import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { filterMovies, getMyBookings } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useCity } from '../../app/city-context'
import { useToast } from '../../app/toast-context'
import { DemoBadge } from '../../components/common/DemoBadge'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { MovieCard } from '../../features/discovery/MovieCard'
import { MovieGrid, MovieGridSkeleton } from '../../features/discovery/MovieGrid'
import { PosterImage } from '../../features/discovery/PosterImage'
import { QuickViewModal } from '../../features/discovery/QuickViewModal'
import { RatingBadge } from '../../features/discovery/RatingBadge'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { formatDuration } from '../../lib/format'
import { useReleaseReminders, useWatchlist } from '../../lib/watchlist'
import type { BookingSummaryDto, MovieCardDto, PageResponse } from '../../types'

interface HomeDiscoveryData {
  nowShowing: PageResponse<MovieCardDto>
  comingSoon: PageResponse<MovieCardDto>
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
  const { isReminded, toggleReminder } = useReleaseReminders()

  const [heroIndex, setHeroIndex] = useState(0)
  const [holdDismissed, setHoldDismissed] = useState(false)
  const [activeHold, setActiveHold] = useState<BookingSummaryDto | null>(null)
  const [heroQuickViewMovie, setHeroQuickViewMovie] = useState<MovieCardDto | null>(null)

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

  const featuredMovies = data?.nowShowing.content.slice(0, 5) ?? []
  const trendingMovies = useMemo(
    () => (data?.nowShowing.content ?? []).slice(0, 6),
    [data?.nowShowing.content],
  )
  const editorialPicks = useMemo(
    () =>
      [...(data?.nowShowing.content ?? [])]
        .sort((a, b) => (b.rating ?? 0) - (a.rating ?? 0))
        .slice(0, 4),
    [data?.nowShowing.content],
  )

  useEffect(() => {
    if (featuredMovies.length <= 1) return
    const timer = window.setInterval(() => {
      setHeroIndex((prev) => (prev + 1) % featuredMovies.length)
    }, 5500)
    return () => window.clearInterval(timer)
  }, [featuredMovies.length])

  const safeHeroIdx = featuredMovies.length > 0 ? heroIndex % featuredMovies.length : 0
  const activeFeatured = featuredMovies[safeHeroIdx]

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
        <a
          href="#demo-events"
          className="inline-flex shrink-0 items-center gap-2 rounded-full border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary shadow-xs transition-colors hover:border-crimson/40 hover:text-crimson"
        >
          <AppIcon name="partyPopper" size={14} className="text-crimson" />
          <span>Events</span>
        </a>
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

      {/* Cinematic Midnight Hero Carousel */}
      <section aria-label="Featured releases">
        {loading ? (
          <Skeleton className="h-72 w-full rounded-3xl" />
        ) : activeFeatured ? (
          <div className="relative overflow-hidden rounded-3xl border border-white/10 bg-slate-header text-text-inverse shadow-[var(--shadow-floating)]">
            {(activeFeatured.backdropUrl || activeFeatured.posterUrl) && (
              <img
                src={activeFeatured.backdropUrl || activeFeatured.posterUrl || undefined}
                alt=""
                aria-hidden="true"
                className={cn(
                  'pointer-events-none absolute inset-0 h-full w-full object-cover opacity-35',
                  !activeFeatured.backdropUrl && 'scale-110 blur-xl',
                )}
              />
            )}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 bg-gradient-to-r from-slate-header via-slate-header/90 to-slate-header/45"
            />
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 bg-gradient-to-t from-slate-header via-transparent to-transparent"
            />

            <div className="relative z-10 flex flex-col gap-6 p-6 md:flex-row md:items-center md:justify-between md:p-10">
              <div className="flex flex-col gap-5 sm:flex-row sm:items-center">
                <PosterImage
                  src={activeFeatured.posterUrl}
                  title={activeFeatured.title}
                  aspect="poster"
                  isDemo={activeFeatured.metadataSource === 'DEMO'}
                  className="hidden h-52 w-36 shrink-0 rounded-2xl shadow-2xl ring-1 ring-white/15 sm:block"
                />
                <div className="max-w-xl space-y-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge variant="crimson">Now Showing in {selectedCity.name}</Badge>
                    {activeFeatured.certification && (
                      <Badge variant="neutral">{activeFeatured.certification}</Badge>
                    )}
                    {activeFeatured.formats.slice(0, 2).map((fmt) => (
                      <Badge key={fmt} variant="info">
                        {fmt}
                      </Badge>
                    ))}
                  </div>

                  <h1 className="font-display text-2xl font-extrabold tracking-tight md:text-4xl">
                    {activeFeatured.title}
                  </h1>

                  <div className="flex flex-wrap items-center gap-3 text-sm text-text-inverse/85">
                    <RatingBadge rating={activeFeatured.rating} votesCount={activeFeatured.votesCount} />
                    <span>{formatDuration(activeFeatured.durationMinutes)}</span>
                    {activeFeatured.genres.length > 0 && (
                      <span>· {activeFeatured.genres.slice(0, 3).join(', ')}</span>
                    )}
                  </div>

                  {activeFeatured.languages.length > 0 && (
                    <p className="text-xs text-text-inverse/75">
                      Available in {activeFeatured.languages.join(' · ')}
                    </p>
                  )}

                  <div className="flex flex-wrap items-center gap-3 pt-1">
                    <Link
                      to={`/movies/${activeFeatured.id}`}
                      className="inline-flex min-h-11 items-center gap-2 rounded-xl bg-crimson px-6 py-2.5 text-sm font-semibold text-text-inverse shadow-lg transition-colors hover:bg-crimson-hover"
                    >
                      <AppIcon name="ticket" size={16} />
                      <span>Book Now</span>
                    </Link>
                    <button
                      type="button"
                      onClick={() => setHeroQuickViewMovie(activeFeatured)}
                      className="inline-flex min-h-11 items-center gap-2 rounded-xl border border-white/25 bg-white/10 px-4 py-2.5 text-sm font-semibold text-text-inverse backdrop-blur-md transition-colors hover:bg-white/20"
                    >
                      <AppIcon name="eye" size={16} />
                      <span>Quick View</span>
                    </button>
                  </div>
                </div>
              </div>

              {featuredMovies.length > 1 && (
                <div className="flex items-center gap-2.5 self-end md:self-end">
                  <button
                    type="button"
                    aria-label="Previous featured movie"
                    onClick={() =>
                      setHeroIndex(
                        (prev) => (prev - 1 + featuredMovies.length) % featuredMovies.length,
                      )
                    }
                    className="inline-flex h-9 w-9 items-center justify-center rounded-full border border-white/20 bg-slate-hover/80 text-sm font-bold text-text-inverse backdrop-blur-xs hover:bg-slate-hover"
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
                        className={`h-2.5 rounded-full transition-all ${
                          idx === safeHeroIdx ? 'w-6 bg-crimson' : 'w-2.5 bg-white/40 hover:bg-white/70'
                        }`}
                      />
                    ))}
                  </div>
                  <button
                    type="button"
                    aria-label="Next featured movie"
                    onClick={() =>
                      setHeroIndex((prev) => (prev + 1) % featuredMovies.length)
                    }
                    className="inline-flex h-9 w-9 items-center justify-center rounded-full border border-white/20 bg-slate-hover/80 text-sm font-bold text-text-inverse backdrop-blur-xs hover:bg-slate-hover"
                  >
                    ›
                  </button>
                </div>
              )}
            </div>
          </div>
        ) : null}
      </section>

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
            movies={data.nowShowing.content}
            cityName={selectedCity.name}
            columns="home"
          />
        ) : null}
      </section>

      {/* Coming Soon with Live Release Countdowns + Remind Me */}
      {data && data.comingSoon.content.length > 0 && (
        <section aria-label="Coming Soon" className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="font-display text-xl font-bold text-text-primary">Coming Soon</h2>
            <Link
              to="/movies?status=COMING_SOON"
              className="text-sm font-semibold text-crimson hover:underline"
            >
              See All ›
            </Link>
          </div>
          <div className="no-scrollbar flex gap-4 overflow-x-auto pb-2">
            {data.comingSoon.content.map((movie) => {
              const reminded = isReminded(movie.id)
              return (
                <div key={movie.id} className="flex w-44 shrink-0 flex-col gap-2 sm:w-48">
                  <MovieCard movie={movie} cityName={selectedCity.name} />
                  <div className="flex items-center justify-between gap-2 rounded-xl border border-border bg-surface px-2.5 py-1.5 text-[11px]">
                    <span className="font-semibold text-text-secondary">
                      {getReleaseCountdownLabel(movie.releaseDate)}
                    </span>
                    <button
                      type="button"
                      onClick={() => {
                        const enabled = toggleReminder(movie.id)
                        showToast({
                          title: enabled
                            ? `Reminder set for ${movie.title}`
                            : `Reminder removed for ${movie.title}`,
                          variant: 'info',
                        })
                      }}
                      className={cn(
                        'font-bold transition-colors',
                        reminded ? 'text-crimson' : 'text-text-primary hover:text-crimson',
                      )}
                    >
                      {reminded ? 'Reminded ✓' : 'Remind Me'}
                    </button>
                  </div>
                </div>
              )
            })}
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

      {/* Demo Multi-Vertical Previews (Rule 6: Clearly Labelled Demo Data / Coming Soon) */}
      <section id="demo-events" aria-label="Live events preview" className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <h2 className="font-display text-xl font-bold text-text-primary">
              Live Events &amp; Experiences
            </h2>
            <DemoBadge kind="demo" />
            <DemoBadge kind="coming-soon" />
          </div>
        </div>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
          {[
            {
              title: 'Indie Acoustic Nights',
              meta: `Music · ${selectedCity.name} Amphitheatre`,
              price: 'Demo preview',
            },
            {
              title: 'Stand-up Comedy Showcase',
              meta: `Comedy · ${selectedCity.name} Studio`,
              price: 'Demo preview',
            },
            {
              title: 'Stage Theatre Festival',
              meta: `Plays · ${selectedCity.name} Playhouse`,
              price: 'Demo preview',
            },
          ].map((ev) => (
            <Card key={ev.title} className="flex flex-col justify-between gap-3">
              <div className="space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-crimson-soft text-crimson">
                    <AppIcon name="partyPopper" size={16} />
                  </span>
                  <DemoBadge kind="coming-soon" />
                </div>
                <h3 className="text-sm font-bold text-text-primary">{ev.title}</h3>
                <p className="text-xs text-text-secondary">{ev.meta}</p>
              </div>
              <p className="text-xs font-medium text-text-muted">{ev.price}</p>
            </Card>
          ))}
        </div>
      </section>

      <section id="demo-fnb" aria-label="Cinema food and beverages preview">
        <Card className="flex flex-col items-start justify-between gap-4 sm:flex-row sm:items-center">
          <div className="flex items-start gap-3">
            <span className="inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-crimson-soft text-crimson">
              <AppIcon name="utensils" size={18} />
            </span>
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="text-base font-bold text-text-primary">
                  Cinema Food &amp; Beverages Pre-Order
                </h2>
                <DemoBadge kind="demo" />
                <DemoBadge kind="coming-soon" />
              </div>
              <p className="mt-1 text-xs text-text-secondary">
                Popcorn, gourmet nachos, and beverage combos pre-order at partner theatres is
                planned for a future release.
              </p>
            </div>
          </div>
          <Link
            to="/cinemas"
            className="inline-flex shrink-0 items-center gap-1.5 rounded-xl border border-border-strong bg-surface px-4 py-2 text-xs font-semibold text-text-primary hover:bg-surface-subtle"
          >
            <span>Explore Partner Theatres</span>
            <AppIcon name="chevronRight" size={14} />
          </Link>
        </Card>
      </section>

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
