import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { filterMovies, getMyBookings } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useCity } from '../../app/city-context'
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
import { useAsync } from '../../hooks/useAsync'
import { formatDuration } from '../../lib/format'
import type { BookingSummaryDto, MovieCardDto, PageResponse } from '../../types'

interface HomeDiscoveryData {
  nowShowing: PageResponse<MovieCardDto>
  comingSoon: PageResponse<MovieCardDto>
}

export function HomePage() {
  const { status: authStatus } = useAuth()
  const { selectedCity, openCityModal } = useCity()
  const [heroIndex, setHeroIndex] = useState(0)
  const [holdDismissed, setHoldDismissed] = useState(false)
  const [activeHold, setActiveHold] = useState<BookingSummaryDto | null>(null)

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
      const [nowShowing, comingSoon] = await Promise.all([
        filterMovies(
          { cityId, status: 'NOW_SHOWING', page: 0, size: 8, sort: 'POPULARITY' },
          signal,
        ),
        filterMovies(
          { cityId, status: 'COMING_SOON', page: 0, size: 6, sort: 'RELEASE_DESC' },
          signal,
        ),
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

  const featuredMovies = data?.nowShowing.content.slice(0, 4) ?? []

  useEffect(() => {
    if (featuredMovies.length <= 1) return
    const timer = window.setInterval(() => {
      setHeroIndex((prev) => (prev + 1) % featuredMovies.length)
    }, 5000)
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
    <div className="space-y-8">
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
                <h2 className="text-base font-bold text-text-primary">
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

      <section aria-label="Featured releases">
        {loading ? (
          <Skeleton className="h-56 w-full rounded-2xl" />
        ) : activeFeatured ? (
          <div className="relative overflow-hidden rounded-2xl bg-slate-header text-text-inverse shadow-md">
            <div className="flex flex-col gap-5 p-6 md:flex-row md:items-center md:justify-between md:p-8">
              <div className="flex items-center gap-5">
                <PosterImage
                  src={activeFeatured.posterUrl}
                  title={activeFeatured.title}
                  aspect="poster"
                  className="hidden h-44 w-28 shrink-0 rounded-xl sm:block"
                />
                <div className="space-y-2.5">
                  <Badge variant="crimson">Now Showing in {selectedCity.name}</Badge>
                  <h1 className="text-2xl font-extrabold tracking-tight md:text-3xl">
                    {activeFeatured.title}
                  </h1>
                  <p className="text-sm text-text-inverse/80">
                    {activeFeatured.certification ? `${activeFeatured.certification} · ` : ''}
                    {formatDuration(activeFeatured.durationMinutes)}
                    {activeFeatured.genres.length > 0
                      ? ` · ${activeFeatured.genres.join(', ')}`
                      : ''}
                  </p>
                  <div className="pt-1">
                    <Link
                      to={`/movies/${activeFeatured.id}`}
                      className="inline-flex min-h-11 items-center rounded-lg bg-crimson px-5 py-2.5 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
                    >
                      Book Now
                    </Link>
                  </div>
                </div>
              </div>

              {featuredMovies.length > 1 && (
                <div className="flex items-center gap-2 self-end md:self-center">
                  <button
                    type="button"
                    aria-label="Previous featured movie"
                    onClick={() =>
                      setHeroIndex(
                        (prev) => (prev - 1 + featuredMovies.length) % featuredMovies.length,
                      )
                    }
                    className="rounded-lg bg-slate-hover px-3 py-2 text-xs font-bold text-text-inverse hover:opacity-90"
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
                        className={`h-2.5 w-2.5 rounded-full transition-colors ${
                          idx === safeHeroIdx ? 'bg-crimson' : 'bg-surface/40'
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
                    className="rounded-lg bg-slate-hover px-3 py-2 text-xs font-bold text-text-inverse hover:opacity-90"
                  >
                    ›
                  </button>
                </div>
              )}
            </div>
          </div>
        ) : null}
      </section>

      <section aria-label="Now Showing" className="space-y-4">
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-xl font-bold text-text-primary">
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
          <MovieGridSkeleton count={8} columns="home" />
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

      {data && data.comingSoon.content.length > 0 && (
        <section aria-label="Coming Soon" className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-xl font-bold text-text-primary">Coming Soon</h2>
            <Link
              to="/movies?status=COMING_SOON"
              className="text-sm font-semibold text-crimson hover:underline"
            >
              See All ›
            </Link>
          </div>
          <div className="flex gap-4 overflow-x-auto pb-2">
            {data.comingSoon.content.map((movie) => (
              <div key={movie.id} className="w-44 shrink-0 sm:w-48">
                <MovieCard movie={movie} cityName={selectedCity.name} />
              </div>
            ))}
          </div>
        </section>
      )}

      <section aria-label="Browse by Cinemas">
        <Card className="flex flex-col items-start justify-between gap-4 bg-slate-subnav text-text-inverse sm:flex-row sm:items-center">
          <div>
            <h2 className="text-lg font-bold">Explore Theatres Near You</h2>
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
            <h2 className="text-xl font-bold text-text-primary">Live Events &amp; Experiences</h2>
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
    </div>
  )
}

export default HomePage
