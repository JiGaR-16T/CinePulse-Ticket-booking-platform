import { type KeyboardEvent, useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { filterMovies, getTheatersByCity } from '../../api'
import { useCity } from '../../app/city-context'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { Spinner } from '../../components/ui/Spinner'
import { useDebounce } from '../../hooks/useDebounce'
import { cn } from '../../lib/classNames'
import type { MovieCardDto, TheaterSummaryDto } from '../../types'
import { PosterImage } from './PosterImage'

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
  const [theaters, setTheaters] = useState<TheaterSummaryDto[]>([])
  const [loading, setLoading] = useState(false)
  const [hasError, setHasError] = useState(false)
  const [activeIndex, setActiveIndex] = useState(-1)

  const canSearch = debouncedQuery.length >= 2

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
        const [moviePage, theaterList] = await Promise.all([
          filterMovies(
            {
              cityId: selectedCity?.id,
              status: 'ALL',
              title: debouncedQuery,
              page: 0,
              size: 5,
            },
            controller.signal,
          ),
          selectedCity
            ? getTheatersByCity(selectedCity.id, debouncedQuery, controller.signal)
            : Promise.resolve([] as TheaterSummaryDto[]),
        ])
        if (active && !controller.signal.aborted) {
          setMovies(moviePage.content)
          setTheaters(theaterList.slice(0, 5))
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
    ? 'Type at least 2 characters to search movies and cinemas.'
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
            type="search"
            autoFocus
            maxLength={100}
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={handleKeyDown}
            placeholder="Search movies, cinemas… (min 2 characters)"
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

        {canSearch && !loading && !hasError && suggestions.length === 0 && (
          <p className="rounded-lg border border-border bg-surface-subtle px-3 py-4 text-center text-sm text-text-secondary">
            No movies or cinemas found for &apos;{debouncedQuery}&apos;
          </p>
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
