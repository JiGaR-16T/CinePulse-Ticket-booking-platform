import { useCallback, useEffect, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { BookingStepper } from '../../features/booking/BookingStepper'
import {
  getFormats,
  getLanguages,
  getMovieDetail,
  getMovieShowsGrouped,
} from '../../api'
import { useCity } from '../../app/city-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Checkbox } from '../../components/ui/CheckboxRadioToggle'
import { Select } from '../../components/ui/Select'
import { Skeleton } from '../../components/ui/Skeleton'
import { DateStrip } from '../../features/showtimes/DateStrip'
import { startSeatSelection } from '../../features/showtimes/seatSelection'
import { groupShowsByTimeOfDay } from '../../features/showtimes/showtimeGroups'
import { ShowPill } from '../../features/showtimes/ShowPill'
import { useAsync } from '../../hooks/useAsync'
import { useBookingWindow } from '../../hooks/useBookingWindow'
import { formatDuration } from '../../lib/format'
import type {
  FormatDto,
  LanguageDto,
  MovieDetailDto,
  TheatreWithShowsDto,
} from '../../types'

interface ShowFilterMetadata {
  formats: FormatDto[]
  languages: LanguageDto[]
}

const PRICE_BUCKETS = [
  { label: 'Any Price', value: '' },
  { label: 'Up to ₹250', value: '250' },
  { label: 'Up to ₹400', value: '400' },
  { label: 'Up to ₹600', value: '600' },
] as const

export function ShowtimesPage() {
  const { id } = useParams<{ id: string }>()
  const movieId = Number.parseInt(id ?? '', 10)
  const validMovieId = Number.isInteger(movieId) && movieId > 0

  const { selectedCity, openCityModal } = useCity()

  useEffect(() => {
    void import('./SeatLayoutPage')
    void import('../../features/booking/cinemaSceneKit').then((kit) => {
      kit.getSharedCinemaTextures()
      kit.getSharedStandardSeatGeometry(false)
      kit.getSharedStandardSeatGeometry(true)
      kit.getSharedReclinerGeometry()
    })
  }, [])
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

  const [formatId, setFormatId] = useState<number | undefined>(undefined)
  const [languageId, setLanguageId] = useState<number | undefined>(undefined)
  const [maxPriceRaw, setMaxPriceRaw] = useState<string>('')
  const [cancellableOnly, setCancellableOnly] = useState(false)

  const maxPrice = maxPriceRaw ? Number(maxPriceRaw) : undefined

  const loadMovie = useCallback(
    (signal: AbortSignal) => getMovieDetail(movieId, selectedCity?.id, signal),
    [movieId, selectedCity?.id],
  )

  const loadMeta = useCallback(async (): Promise<ShowFilterMetadata> => {
    const [formats, languages] = await Promise.all([getFormats(), getLanguages()])
    return { formats, languages }
  }, [])

  const loadShows = useCallback(
    (signal: AbortSignal) => {
      if (!selectedCity) return Promise.resolve([] as TheatreWithShowsDto[])
      return getMovieShowsGrouped(
        movieId,
        {
          cityId: selectedCity.id,
          date: selectedDate,
          formatId,
          languageId,
          maxPrice,
          cancellableOnly: cancellableOnly ? true : undefined,
        },
        signal,
      )
    },
    [movieId, selectedCity, selectedDate, formatId, languageId, maxPrice, cancellableOnly],
  )

  const {
    data: movie,
    error: movieError,
    loading: movieLoading,
  } = useAsync<MovieDetailDto>(loadMovie, [movieId, selectedCity?.id], {
    enabled: validMovieId,
  })

  const { data: meta } = useAsync<ShowFilterMetadata>(loadMeta, [])

  const {
    data: theaters,
    error: showsError,
    loading: showsLoading,
    refetch,
  } = useAsync<TheatreWithShowsDto[]>(
    loadShows,
    [movieId, selectedCity?.id, selectedDate, formatId, languageId, maxPrice, cancellableOnly],
    { enabled: validMovieId && Boolean(selectedCity) && Boolean(selectedDate) },
  )

  const hasActiveFilters =
    formatId !== undefined ||
    languageId !== undefined ||
    Boolean(maxPriceRaw) ||
    cancellableOnly

  const clearFilters = () => {
    setFormatId(undefined)
    setLanguageId(undefined)
    setMaxPriceRaw('')
    setCancellableOnly(false)
  }

  const currentDateIndex = dates.findIndex((d) => d.dateIso === selectedDate)
  const nextStripDate =
    currentDateIndex >= 0 && currentDateIndex < dates.length - 1
      ? dates[currentDateIndex + 1]
      : null

  if (!validMovieId || movieError?.status === 404 || showsError?.status === 404) {
    return (
      <div className="mx-auto max-w-lg py-12 text-center">
        <Card>
          <p className="text-sm font-semibold text-crimson">404</p>
          <h1 className="mt-2 text-2xl font-bold text-text-primary">Movie not found</h1>
          <div className="mt-6">
            <Link
              to="/movies"
              className="inline-flex items-center rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Browse All Movies
            </Link>
          </div>
        </Card>
      </div>
    )
  }

  return (
    <div className="space-y-5">
      <BookingStepper currentStep="showtime" />
      <header className="rounded-2xl bg-slate-header p-5 text-text-inverse shadow-sm">
        {movieLoading || !movie ? (
          <Skeleton className="h-14 w-64 bg-slate-hover" />
        ) : (
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <div className="flex flex-wrap items-center gap-3 text-xs font-semibold">
                <Link
                  to={`/movies/${movie.id}`}
                  className="text-text-inverse/85 hover:text-text-inverse"
                >
                  ‹ Back to Movie Details
                </Link>
                <Link to="/" className="text-text-inverse/75 hover:text-text-inverse">
                  Home
                </Link>
                <Link to="/bookings" className="text-text-inverse/75 hover:text-text-inverse">
                  My Bookings
                </Link>
              </div>
              <h1 className="mt-1 text-2xl font-extrabold">{movie.title}</h1>
              <p className="mt-1 text-xs text-text-inverse/80">
                {movie.certification ? `${movie.certification} · ` : ''}
                {formatDuration(movie.durationMinutes)}
                {movie.genres.length > 0 ? ` · ${movie.genres.join(', ')}` : ''}
              </p>
            </div>
            {selectedCity && (
              <Button variant="secondary" size="sm" onClick={openCityModal}>
                {selectedCity.name} ›
              </Button>
            )}
          </div>
        )}
      </header>

      {!selectedCity ? (
        <EmptyState
          title="Select a city to view showtimes"
          description="Showtimes are scoped to cinemas in your chosen city."
          action={<Button onClick={openCityModal}>Select City</Button>}
        />
      ) : (
        <>
          <div className="sticky top-14 z-20 space-y-3 rounded-xl border border-border bg-surface p-3 shadow-xs md:top-26">
            <DateStrip
              dates={dates}
              selectedDate={selectedDate}
              onSelectDate={setSelectedDate}
            />

            <div className="flex flex-wrap items-center gap-3 border-t border-border pt-3">
              <div className="w-36">
                <Select
                  id="showtime-filter-format"
                  name="formatId"
                  aria-label="Filter by format"
                  value={formatId ?? ''}
                  onChange={(e) =>
                    setFormatId(e.target.value ? Number(e.target.value) : undefined)
                  }
                >
                  <option value="">All Formats</option>
                  {(meta?.formats ?? []).map((fmt) => (
                    <option key={fmt.id} value={fmt.id}>
                      {fmt.code}
                    </option>
                  ))}
                </Select>
              </div>

              <div className="w-40">
                <Select
                  id="showtime-filter-language"
                  name="languageId"
                  aria-label="Filter by language"
                  value={languageId ?? ''}
                  onChange={(e) =>
                    setLanguageId(e.target.value ? Number(e.target.value) : undefined)
                  }
                >
                  <option value="">All Languages</option>
                  {(meta?.languages ?? []).map((lang) => (
                    <option key={lang.id} value={lang.id}>
                      {lang.name}
                    </option>
                  ))}
                </Select>
              </div>

              <div className="w-36">
                <Select
                  id="showtime-filter-max-price"
                  name="maxPrice"
                  aria-label="Filter by price range"
                  value={maxPriceRaw}
                  onChange={(e) => setMaxPriceRaw(e.target.value)}
                >
                  {PRICE_BUCKETS.map((b) => (
                    <option key={b.label} value={b.value}>
                      {b.label}
                    </option>
                  ))}
                </Select>
              </div>

              <Checkbox
                id="cancellable-only"
                checked={cancellableOnly}
                onChange={(e) => setCancellableOnly(e.target.checked)}
                label="Cancellable Only"
              />

              {hasActiveFilters && (
                <Button variant="ghost" size="sm" onClick={clearFilters}>
                  Reset Filters
                </Button>
              )}
            </div>
          </div>

          {showsLoading ? (
            <div className="space-y-4" aria-busy="true">
              {Array.from({ length: 4 }).map((_, idx) => (
                <Skeleton key={idx} className="h-32 w-full rounded-xl" />
              ))}
            </div>
          ) : showsError ? (
            <ErrorState
              title="Unable to load showtimes"
              error={showsError}
              onRetry={refetch}
              className="space-y-2"
            />
          ) : theaters && theaters.length === 0 ? (
            <EmptyState
              title={`No shows scheduled for ${movie?.title ?? 'this movie'} on ${selectedDate} in ${selectedCity.name}`}
              description="Try choosing another date or relaxing active filters."
              action={
                <div className="flex flex-wrap justify-center gap-2">
                  {nextStripDate && (
                    <Button
                      onClick={() => setSelectedDate(nextStripDate.dateIso)}
                    >
                      Try Next Available Date ({nextStripDate.dayNum} {nextStripDate.monthShort})
                    </Button>
                  )}
                  {hasActiveFilters && (
                    <Button variant="secondary" onClick={clearFilters}>
                      Clear Filters
                    </Button>
                  )}
                  <Button variant="secondary" onClick={openCityModal}>
                    Change City
                  </Button>
                </div>
              }
            />
          ) : theaters ? (
            <div className="space-y-4">
              {theaters.map((theater) => (
                <Card key={theater.id} className="space-y-3">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div>
                      <Link
                        to={`/cinemas/${theater.id}/shows`}
                        className="text-base font-bold text-text-primary hover:text-crimson"
                      >
                        {theater.name}
                      </Link>
                      <p className="text-xs text-text-secondary">
                        {theater.area ? `${theater.area} · ` : ''}
                        {theater.address}
                      </p>
                    </div>

                    <Badge variant={theater.allowsCancellation ? 'success' : 'neutral'}>
                      {theater.allowsCancellation
                        ? 'Cancellation Available'
                        : 'Non-Cancellable'}
                    </Badge>
                  </div>

                  <div className="space-y-3">
                    {groupShowsByTimeOfDay(theater.shows, theater.timezone).map((bucket) => (
                      <div key={bucket.key} className="space-y-1.5">
                        <p className="text-[11px] font-bold tracking-wider text-text-muted uppercase">
                          {bucket.label}
                        </p>
                        <div className="grid grid-cols-2 gap-2.5 sm:flex sm:flex-wrap">
                          {bucket.shows.map((show) => (
                            <ShowPill
                              key={show.showId}
                              show={show}
                              timezone={theater.timezone}
                              movieTitle={movie?.title ?? ''}
                              theatreName={theater.name}
                              onSelect={() =>
                                startSeatSelection({
                                  showId: show.showId,
                                  theatreName: theater.name,
                                  movieTitle: movie?.title ?? '',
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
              <div className="flex flex-wrap items-center justify-center gap-5 rounded-2xl border border-border bg-surface px-4 py-2.5 text-xs text-text-secondary">
                <span className="inline-flex items-center gap-1.5">
                  <span className="h-2.5 w-2.5 rounded-full bg-seat-available" aria-hidden="true" />
                  Available
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <span className="h-2.5 w-2.5 rounded-full bg-seat-filling-fast" aria-hidden="true" />
                  Filling Fast
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <span className="h-2.5 w-2.5 rounded-full bg-text-muted" aria-hidden="true" />
                  M-Ticket &amp; Box Office Supported
                </span>
              </div>
            </div>
          ) : null}
        </>
      )}
    </div>
  )
}

export default ShowtimesPage
