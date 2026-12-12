import { useCallback, useMemo } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { getTheaterShowsGrouped, getTheatersByCity } from '../../api'
import { useCity } from '../../app/city-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { PosterImage } from '../../features/discovery/PosterImage'
import { DateStrip } from '../../features/showtimes/DateStrip'
import { startSeatSelection } from '../../features/showtimes/seatSelection'
import { groupShowsByTimeOfDay } from '../../features/showtimes/showtimeGroups'
import { ShowPill } from '../../features/showtimes/ShowPill'
import { useAsync } from '../../hooks/useAsync'
import { useBookingWindow } from '../../hooks/useBookingWindow'
import { formatDuration } from '../../lib/format'
import type { MovieWithShowsDto, TheaterSummaryDto } from '../../types'

export function CinemaShowsPage() {
  const { theaterId } = useParams<{ theaterId: string }>()
  const parsedTheaterId = Number.parseInt(theaterId ?? '', 10)
  const validTheaterId = Number.isInteger(parsedTheaterId) && parsedTheaterId > 0

  const { selectedCity } = useCity()
  const [searchParams, setSearchParams] = useSearchParams()
  const { dates } = useBookingWindow()
  const urlDate = searchParams.get('date')
  const selectedDate =
    urlDate && dates.some((d) => d.dateIso === urlDate)
      ? urlDate
      : (dates[0]?.dateIso ?? '')

  const setSelectedDate = useCallback(
    (nextDate: string) => {
      setSearchParams((prev) => {
        const next = new URLSearchParams(prev)
        next.set('date', nextDate)
        return next
      })
    },
    [setSearchParams],
  )

  const loadTheaters = useCallback(
    (signal: AbortSignal) => {
      if (!selectedCity) return Promise.resolve([] as TheaterSummaryDto[])
      return getTheatersByCity(selectedCity.id, undefined, signal)
    },
    [selectedCity],
  )

  const { data: cityTheaters } = useAsync<TheaterSummaryDto[]>(
    loadTheaters,
    [selectedCity?.id],
    { enabled: Boolean(selectedCity) },
  )

  const activeTheater = useMemo(
    () => cityTheaters?.find((t) => t.id === parsedTheaterId) ?? null,
    [cityTheaters, parsedTheaterId],
  )

  const loadShows = useCallback(
    (signal: AbortSignal) =>
      getTheaterShowsGrouped(parsedTheaterId, selectedDate, signal),
    [parsedTheaterId, selectedDate],
  )

  const {
    data: groupedMovies,
    error,
    loading,
    refetch,
  } = useAsync<MovieWithShowsDto[]>(loadShows, [parsedTheaterId, selectedDate], {
    enabled: validTheaterId && Boolean(selectedDate),
  })

  if (!validTheaterId || error?.status === 404) {
    return (
      <div className="mx-auto max-w-lg py-12 text-center">
        <Card>
          <p className="text-sm font-semibold text-crimson">404</p>
          <h1 className="mt-2 text-2xl font-bold text-text-primary">Theatre not found</h1>
          <p className="mt-2 text-sm text-text-secondary">
            The requested cinema could not be found or is no longer active.
          </p>
          <div className="mt-6">
            <Link
              to="/cinemas"
              className="inline-flex items-center rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Back to All Cinemas
            </Link>
          </div>
        </Card>
      </div>
    )
  }

  const theatreName = activeTheater?.name ?? `Cinema #${parsedTheaterId}`
  const theatreTimezone = activeTheater?.timezone ?? 'Asia/Kolkata'

  return (
    <div className="space-y-6">
      <div className="rounded-2xl bg-slate-header p-6 text-text-inverse shadow-sm">
        <Link
          to="/cinemas"
          className="text-xs font-semibold text-text-inverse/80 hover:text-text-inverse"
        >
          ‹ Back to All Cinemas
        </Link>
        <div className="mt-2 flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-extrabold">{theatreName}</h1>
            {activeTheater && (
              <p className="mt-1 text-sm text-text-inverse/80">
                {activeTheater.area ? `${activeTheater.area} · ` : ''}
                {activeTheater.address}
              </p>
            )}
          </div>
          {activeTheater && (
            <Badge variant={activeTheater.allowsCancellation ? 'success' : 'neutral'}>
              {activeTheater.allowsCancellation
                ? 'Cancellation Available'
                : 'Non-Cancellable'}
            </Badge>
          )}
        </div>
      </div>

      <div className="sticky top-14 z-20 rounded-xl border border-border bg-surface p-3 shadow-xs md:top-26">
        <DateStrip
          dates={dates}
          selectedDate={selectedDate}
          onSelectDate={setSelectedDate}
        />
      </div>

      {loading ? (
        <div className="space-y-4" aria-busy="true">
          {Array.from({ length: 4 }).map((_, idx) => (
            <Skeleton key={idx} className="h-32 w-full rounded-xl" />
          ))}
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load cinema showtimes"
          error={error}
          onRetry={refetch}
        />
      ) : groupedMovies && groupedMovies.length === 0 ? (
        <EmptyState
          title={`No shows scheduled at this cinema on ${selectedDate}`}
          description="Try another date from the strip above."
        />
      ) : groupedMovies ? (
        <div className="space-y-4">
          {groupedMovies.map((movie) => (
            <Card key={movie.id} className="space-y-4">
              <div className="flex items-center gap-3">
                <PosterImage
                  src={movie.posterUrl}
                  title={movie.title}
                  aspect="poster"
                  className="h-16 w-11 shrink-0 rounded"
                />
                <div>
                  <Link
                    to={`/movies/${movie.id}`}
                    className="text-base font-bold text-text-primary hover:text-crimson"
                  >
                    {movie.title}
                  </Link>
                  <p className="text-xs text-text-secondary">
                    {movie.certification ? `${movie.certification} · ` : ''}
                    {formatDuration(movie.durationMinutes)}
                    {movie.rating ? ` · ★ ${Number(movie.rating).toFixed(1)}` : ''}
                  </p>
                </div>
              </div>

              <div className="space-y-3">
                {groupShowsByTimeOfDay(movie.shows, theatreTimezone).map((bucket) => (
                  <div key={bucket.key} className="space-y-1.5">
                    <p className="text-[11px] font-bold tracking-wider text-text-muted uppercase">
                      {bucket.label}
                    </p>
                    <div className="flex flex-wrap gap-2.5">
                      {bucket.shows.map((show) => (
                        <ShowPill
                          key={show.showId}
                          show={show}
                          timezone={theatreTimezone}
                          movieTitle={movie.title}
                          theatreName={theatreName}
                          onSelect={() =>
                            startSeatSelection({
                              showId: show.showId,
                              theatreName,
                              movieTitle: movie.title,
                              startAtLocal: show.startAtLocal,
                              availableSeats: show.availableSeats,
                              tierPriceSummary: show.tierPriceSummary,
                            })
                          }
                        />
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            </Card>
          ))}
        </div>
      ) : null}
    </div>
  )
}

export default CinemaShowsPage
