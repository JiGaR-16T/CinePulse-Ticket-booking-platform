import { type KeyboardEvent, useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { filterMovies, getTheatersByCity } from '../../api'
import { useCity } from '../../app/city-context'
import { AppIcon } from '../../components/ui/AppIcon'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { Spinner } from '../../components/ui/Spinner'
import { useDebounce } from '../../hooks/useDebounce'
import { cn } from '../../lib/classNames'
import type { MovieCardDto, TheaterSummaryDto } from '../../types'
import { PosterImage } from './PosterImage'

const RECENT_SEARCHES_KEY = 'cinepulse.recentSearches'

function loadRecentSearches(): string[] {
  try {
    const raw = window.localStorage.getItem(RECENT_SEARCHES_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.filter((x): x is string => typeof x === 'string').slice(0, 6) : []
  } catch {
    return []
  }
}

export interface GlobalSearchOverlayProps {
  open: boolean
  onClose: () => void
}

type SearchSuggestion =
  | { kind: 'movie'; key: string; to: string; movie: MovieCardDto }
  | { kind: 'theater'; key: string; to: string; theater: TheaterSummaryDto }

export function GlobalSearchOverlay({ open, onClose }: GlobalSearchOverlayProps) {
  const navigate = useNavigate()
  const { selectedCity } = useCity()

  const [query, setQuery] = useState('')
  const debouncedQuery = useDebounce(query.trim().slice(0, 100), 300)

  const [movies, setMovies] = useState<MovieCardDto[]>([])
  const [trending, setTrending] = useState<MovieCardDto[]>([])
  const [theaters, setTheaters] = useState<TheaterSummaryDto[]>([])
  const [loading, setLoading] = useState(false)
  const [hasError, setHasError] = useState(false)
  const [activeIndex, setActiveIndex] = useState(-1)
  const [recentSearches, setRecentSearches] = useState<string[]>(() => loadRecentSearches())

  const canSearch = debouncedQuery.length >= 1

  useEffect(() => {
    if (!open || !selectedCity) return
    const controller = new AbortController()
    filterMovies(
      { cityId: selectedCity.id, status: 'NOW_SHOWING', page: 0, size: 4, sort: 'POPULARITY' },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          setTrending(res.content.slice(0, 4))
        }
      })
      .catch(() => {
        // Non-blocking trending fallback
      })
    return () => controller.abort()
  }, [open, selectedCity])

  useEffect(() => {
    if (!open || !canSearch) {
      return
    }
    const controller = new AbortController()
    let active = true

    Promise.resolve()
      .then(async () => {
        if (!active || controller.signal.aborted) return
        setLoading(true)
        setHasError(false)
        const [movieRes, theaterRes] = await Promise.allSettled([
          filterMovies(
            {
              cityId: selectedCity?.id,
              status: 'ALL',
              title: debouncedQuery,
              page: 0,
              size: 6,
            },
            controller.signal,
          ),
          selectedCity
            ? getTheatersByCity(selectedCity.id, debouncedQuery, controller.signal)
            : Promise.resolve([] as TheaterSummaryDto[]),
        ])
        if (active && !controller.signal.aborted) {
          const moviesOk = movieRes.status === 'fulfilled'
          const theatersOk = theaterRes.status === 'fulfilled'
          setHasError(!moviesOk && !theatersOk)
          setMovies(moviesOk ? movieRes.value.content : [])
          setTheaters(theatersOk ? theaterRes.value.slice(0, 5) : [])
          setActiveIndex(-1)
          setLoading(false)
        }
      })
      .catch(() => {
        if (active && !controller.signal.aborted) {
          setHasError(true)
          setMovies([])
          setTheaters([])
          setLoading(false)
        }
      })

    return () => {
      active = false
      controller.abort()
    }
  }, [open, canSearch, debouncedQuery, selectedCity])

  const visibleMovies = canSearch ? movies : []
  const visibleTheaters = canSearch ? theaters : []

  const suggestions: SearchSuggestion[] = [
    ...visibleMovies.map(
      (movie): SearchSuggestion => ({
        kind: 'movie',
        key: `movie-${movie.id}`,
        to: `/movies/${movie.id}`,
        movie,
      }),
    ),
    ...visibleTheaters.map(
      (theater): SearchSuggestion => ({
        kind: 'theater',
        key: `theater-${theater.id}`,
        to: `/cinemas/${theater.id}/shows`,
        theater,
      }),
    ),
  ]

  const goToTarget = (to: string) => {
    onClose()
    navigate(to)
  }

  const handleSubmitAll = () => {
    const trimmed = query.trim().slice(0, 100)
    if (trimmed.length >= 2) {
      const next = [trimmed, ...recentSearches.filter((q) => q.toLowerCase() !== trimmed.toLowerCase())].slice(0, 6)
      setRecentSearches(next)
      try {
        window.localStorage.setItem(RECENT_SEARCHES_KEY, JSON.stringify(next))
      } catch {
        // Ignore storage errors
      }
    }
    onClose()
    if (trimmed.length > 0) {
      navigate(`/movies?title=${encodeURIComponent(trimmed)}`)
    } else {
      navigate('/movies')
    }
  }

  const handleKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown' && suggestions.length > 0) {
      event.preventDefault()
      setActiveIndex((prev) => (prev + 1) % suggestions.length)
      return
    }
    if (event.key === 'ArrowUp' && suggestions.length > 0) {
      event.preventDefault()
      setActiveIndex((prev) => (prev <= 0 ? suggestions.length - 1 : prev - 1))
      return
    }
    if (event.key === 'Enter') {
      event.preventDefault()
      if (activeIndex >= 0 && activeIndex < suggestions.length) {
        goToTarget(suggestions[activeIndex].to)
      } else {
        handleSubmitAll()
      }
    }
  }

  const trimmedLen = query.trim().length
  const liveStatusText = !canSearch
    ? 'Type to search movies and cinemas.'
    : loading
      ? 'Searching movies and cinemas…'
      : hasError
        ? 'Search temporarily unavailable — press Enter to retry on Movies page'
        : suggestions.length === 0
          ? `No movies or cinemas found for '${debouncedQuery}'`
          : `Found ${visibleMovies.length} movies and ${visibleTheaters.length} cinemas.`

  return (
    <Modal open={open} onClose={onClose} title="Search Movies & Cinemas" size="lg">
      <div className="space-y-4">
        <div className="relative flex items-center gap-2">
          <input
            type="text"
            autoFocus
            maxLength={100}
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={handleKeyDown}
            placeholder="Search movies, cinemas…"
            aria-label="Search movies and cinemas"
            aria-activedescendant={
              activeIndex >= 0 && suggestions[activeIndex]
                ? `search-opt-${suggestions[activeIndex].key}`
                : undefined
            }
            className="block w-full rounded-lg border border-border-strong bg-surface py-2.5 pr-20 pl-3 text-sm text-text-primary placeholder:text-text-muted"
          />
          {loading && canSearch && (
            <span className="absolute right-12">
              <Spinner size="sm" label="Searching" />
            </span>
          )}
          {trimmedLen > 0 && (
            <button
              type="button"
              onClick={() => {
                setQuery('')
                setActiveIndex(-1)
              }}
              aria-label="Clear search"
              className="absolute right-2 rounded px-2 py-1 text-xs font-semibold text-text-secondary hover:bg-surface-subtle"
            >
              ×
            </button>
          )}
        </div>

        <p aria-live="polite" className="text-xs text-text-secondary">
          {liveStatusText}
        </p>

        {canSearch && loading && (
          <div className="space-y-2" aria-hidden="true">
            {Array.from({ length: 3 }).map((_, idx) => (
              <Skeleton key={idx} className="h-12 w-full" />
            ))}
          </div>
        )}

        {canSearch && !loading && hasError && (
          <p role="alert" className="rounded-lg bg-warning-bg px-3 py-2 text-xs text-warning">
            Search temporarily unavailable — press Enter to retry on Movies page
          </p>
        )}

        {!canSearch && recentSearches.length > 0 && (
          <section aria-label="Recent searches" className="space-y-2">
            <div className="flex items-center justify-between">
              <h3 className="text-xs font-bold tracking-wide text-text-secondary uppercase">
                Recent Searches
              </h3>
              <button
                type="button"
                onClick={() => {
                  setRecentSearches([])
                  try {
                    window.localStorage.removeItem(RECENT_SEARCHES_KEY)
                  } catch {
                    // Ignore storage errors
                  }
                }}
                className="text-[11px] font-semibold text-text-muted hover:text-crimson"
              >
                Clear all
              </button>
            </div>
            <div className="flex flex-wrap gap-2">
              {recentSearches.map((term) => (
                <button
                  key={term}
                  type="button"
                  onClick={() => setQuery(term)}
                  className="inline-flex items-center gap-1.5 rounded-full border border-border bg-surface-subtle px-3 py-1 text-xs font-medium text-text-primary hover:border-crimson/40 hover:text-crimson"
                >
                  <AppIcon name="clock" size={12} className="text-text-muted" />
                  <span>{term}</span>
                </button>
              ))}
            </div>
          </section>
        )}

        {!canSearch && trending.length > 0 && (
          <section aria-label="Trending Now" className="space-y-2.5">
            <h3 className="flex items-center gap-1.5 text-xs font-bold tracking-wide text-text-secondary uppercase">
              <AppIcon name="sparkles" size={14} className="text-crimson" />
              <span>Trending Now</span>
            </h3>
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              {trending.map((m) => (
                <Link
                  key={m.id}
                  to={`/movies/${m.id}`}
                  onClick={onClose}
                  className="flex items-center gap-3 rounded-xl border border-border bg-surface-subtle/60 p-2 text-sm transition-colors hover:border-crimson/40 hover:bg-surface"
                >
                  <PosterImage
                    src={m.posterUrl}
                    title={m.title}
                    aspect="poster"
                    className="h-12 w-9 shrink-0 rounded-lg"
                  />
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-semibold text-text-primary">{m.title}</p>
                    <p className="truncate text-xs text-text-secondary">
                      {m.genres.slice(0, 2).join(', ') || 'Movies'}
                    </p>
                  </div>
                </Link>
              ))}
            </div>
          </section>
        )}

        {canSearch && !loading && !hasError && suggestions.length === 0 && (
          <div className="space-y-4">
            <p className="rounded-xl border border-border bg-surface-subtle px-3 py-4 text-center text-sm text-text-secondary">
              No movies or cinemas found for &apos;{debouncedQuery}&apos;
            </p>
            {trending.length > 0 && (
              <section aria-label="Popular right now" className="space-y-2">
                <h3 className="text-xs font-bold tracking-wide text-text-secondary uppercase">
                  Popular Right Now
                </h3>
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                  {trending.map((m) => (
                    <Link
                      key={m.id}
                      to={`/movies/${m.id}`}
                      onClick={onClose}
                      className="flex items-center gap-2.5 rounded-xl border border-border p-2 text-xs hover:bg-surface-subtle"
                    >
                      <PosterImage
                        src={m.posterUrl}
                        title={m.title}
                        aspect="poster"
                        className="h-10 w-7 shrink-0 rounded"
                      />
                      <span className="truncate font-semibold text-text-primary">{m.title}</span>
                    </Link>
                  ))}
                </div>
              </section>
            )}
          </div>
        )}

        {canSearch && !loading && !hasError && suggestions.length > 0 && (
          <div className="space-y-4">
            {visibleMovies.length > 0 && (
              <section aria-label="Movies">
                <h3 className="mb-1.5 text-xs font-bold tracking-wide text-text-secondary uppercase">
                  Movies
                </h3>
                <ul role="listbox" aria-label="Movie search suggestions" className="space-y-1">
                  {visibleMovies.map((movie, idx) => {
                    const isHighlighted = activeIndex === idx
                    return (
                      <li
                        key={movie.id}
                        id={`search-opt-movie-${movie.id}`}
                        role="option"
                        aria-selected={isHighlighted}
                      >
                        <button
                          type="button"
                          onClick={() => goToTarget(`/movies/${movie.id}`)}
                          className={cn(
                            'flex w-full items-center gap-3 rounded-lg border px-3 py-2 text-left transition-colors',
                            isHighlighted
                              ? 'border-crimson bg-crimson-soft'
                              : 'border-transparent hover:bg-surface-subtle',
                          )}
                        >
                          <PosterImage
                            src={movie.posterUrl}
                            title={movie.title}
                            aspect="poster"
                            className="h-12 w-8 shrink-0 rounded"
                          />
                          <div className="min-w-0 flex-1">
                            <p className="truncate text-sm font-semibold text-text-primary">
                              {movie.title}
                            </p>
                            <p className="truncate text-xs text-text-secondary">
                              {movie.languages.join(', ')} · {movie.derivedStatus.replaceAll('_', ' ')}
                            </p>
                          </div>
                        </button>
                      </li>
                    )
                  })}
                </ul>
              </section>
            )}

            {visibleTheaters.length > 0 && (
              <section aria-label="Cinemas">
                <h3 className="mb-1.5 text-xs font-bold tracking-wide text-text-secondary uppercase">
                  Cinemas
                </h3>
                <ul role="listbox" aria-label="Cinema search suggestions" className="space-y-1">
                  {visibleTheaters.map((theater, idx) => {
                    const combinedIndex = visibleMovies.length + idx
                    const isHighlighted = activeIndex === combinedIndex
                    return (
                      <li
                        key={theater.id}
                        id={`search-opt-theater-${theater.id}`}
                        role="option"
                        aria-selected={isHighlighted}
                      >
                        <button
                          type="button"
                          onClick={() => goToTarget(`/cinemas/${theater.id}/shows`)}
                          className={cn(
                            'flex w-full items-center justify-between rounded-lg border px-3 py-2 text-left transition-colors',
                            isHighlighted
                              ? 'border-crimson bg-crimson-soft'
                              : 'border-transparent hover:bg-surface-subtle',
                          )}
                        >
                          <div className="min-w-0">
                            <p className="truncate text-sm font-semibold text-text-primary">
                              {theater.name}
                            </p>
                            <p className="truncate text-xs text-text-secondary">
                              {theater.area ?? theater.address}
                            </p>
                          </div>
                          <span className="text-xs font-semibold text-crimson">Shows ›</span>
                        </button>
                      </li>
                    )
                  })}
                </ul>
              </section>
            )}
          </div>
        )}

        <div className="flex items-center justify-between border-t border-border pt-3">
          <span className="text-xs text-text-muted">Press Enter to view all results</span>
          <Link
            to={
              query.trim().length > 0
                ? `/movies?title=${encodeURIComponent(query.trim())}`
                : '/movies'
            }
            onClick={onClose}
            className="text-xs font-semibold text-crimson hover:underline"
          >
            See all results in Movies ›
          </Link>
        </div>
      </div>
    </Modal>
  )
}
