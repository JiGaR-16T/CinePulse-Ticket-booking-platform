import { useCallback, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { filterMovies, getFormats, getGenres, getLanguages } from '../../api'
import { useCity } from '../../app/city-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Modal } from '../../components/ui/Modal'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { Tabs, type TabItem } from '../../components/ui/Tabs'
import { type ActiveFilterChip, FilterChips } from '../../features/discovery/FilterChips'
import { FilterSidebar, MobileFilterDrawer } from '../../features/discovery/FilterSidebar'
import { MovieGrid, MovieGridSkeleton } from '../../features/discovery/MovieGrid'
import { PosterImage } from '../../features/discovery/PosterImage'
import { RatingBadge } from '../../features/discovery/RatingBadge'
import { TrailerButton } from '../../features/discovery/TrailerButton'
import { useAsync } from '../../hooks/useAsync'
import { useMediaQuery } from '../../hooks/useMediaQuery'
import { formatDuration } from '../../lib/format'
import { sortMoviesByPosterQuality } from '../../lib/posterQuality'
import {
  type CatalogFilterState,
  parseCatalogFilters,
  serializeCatalogFilters,
} from '../../lib/movieFilters'
import type {
  FormatDto,
  GenreDto,
  LanguageDto,
  MovieCardDto,
  MovieSortOption,
  MovieStatusFilter,
  PageResponse,
} from '../../types'

interface CatalogMetadata {
  genres: GenreDto[]
  languages: LanguageDto[]
  formats: FormatDto[]
}

export function MoviesCatalogPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { selectedCity, openCityModal } = useCity()
  const isDesktopFilters = useMediaQuery('(min-width: 1024px)')
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [viewMode, setViewMode] = useState<'grid' | 'list'>('grid')
  const [compareIds, setCompareIds] = useState<number[]>([])
  const [compareOpen, setCompareOpen] = useState(false)

  const filters = useMemo(() => parseCatalogFilters(searchParams), [searchParams])

  const updateFilters = useCallback(
    (patch: Partial<CatalogFilterState>) => {
      const next: CatalogFilterState = { ...filters, ...patch }
      setSearchParams(serializeCatalogFilters(next))
    },
    [filters, setSearchParams],
  )

  const resetAllFilters = useCallback(() => {
    setSearchParams(
      serializeCatalogFilters({
        status: 'NOW_SHOWING',
        sort: 'POPULARITY',
        page: 0,
      }),
    )
  }, [setSearchParams])

  const loadMetadata = useCallback(async (): Promise<CatalogMetadata> => {
    const [genres, languages, formats] = await Promise.all([
      getGenres(),
      getLanguages(),
      getFormats(),
    ])
    return { genres, languages, formats }
  }, [])

  const {
    data: metadata,
    error: metadataError,
    loading: metadataLoading,
  } = useAsync<CatalogMetadata>(loadMetadata, [])

  const loadMovies = useCallback(
    async (signal: AbortSignal): Promise<PageResponse<MovieCardDto>> => {
      const baseQuery = {
        cityId: selectedCity?.id,
        status: filters.status,
        genreId: filters.genreId,
        languageId: filters.languageId,
        formatId: filters.formatId,
        title: filters.title,
        minRating: filters.minRating,
        sort: filters.sort,
      }
      const first = await filterMovies({ ...baseQuery, page: 0, size: 24 }, signal)
      if (first.totalPages <= 1) return first
      const rest = await Promise.all(
        Array.from({ length: first.totalPages - 1 }, (_, idx) =>
          filterMovies({ ...baseQuery, page: idx + 1, size: 24 }, signal),
        ),
      )
      return {
        ...first,
        content: [first.content, ...rest.map((r) => r.content)].flat(),
        totalPages: 1,
        last: true,
      }
    },
    [selectedCity?.id, filters],
  )

  const {
    data: pageData,
    error: moviesError,
    loading: moviesLoading,
    refetch,
  } = useAsync<PageResponse<MovieCardDto>>(loadMovies, [selectedCity?.id, filters])

  const activeChips: ActiveFilterChip[] = useMemo(() => {
    const chips: ActiveFilterChip[] = []
    if (filters.title) {
      chips.push({
        key: 'title',
        label: `Search: "${filters.title}"`,
        onRemove: () => updateFilters({ title: undefined, page: 0 }),
      })
    }
    if (filters.languageId) {
      const lang = metadata?.languages.find((l) => l.id === filters.languageId)
      chips.push({
        key: 'languageId',
        label: lang ? lang.name : `Language #${filters.languageId}`,
        onRemove: () => updateFilters({ languageId: undefined, page: 0 }),
      })
    }
    if (filters.genreId) {
      const genre = metadata?.genres.find((g) => g.id === filters.genreId)
      chips.push({
        key: 'genreId',
        label: genre ? genre.name : `Genre #${filters.genreId}`,
        onRemove: () => updateFilters({ genreId: undefined, page: 0 }),
      })
    }
    if (filters.formatId) {
      const fmt = metadata?.formats.find((f) => f.id === filters.formatId)
      chips.push({
        key: 'formatId',
        label: fmt ? fmt.code : `Format #${filters.formatId}`,
        onRemove: () => updateFilters({ formatId: undefined, page: 0 }),
      })
    }
    if (filters.minRating !== undefined) {
      chips.push({
        key: 'minRating',
        label: `Rating ${filters.minRating}+ ★`,
        onRemove: () => updateFilters({ minRating: undefined, page: 0 }),
      })
    }
    return chips
  }, [filters, metadata, updateFilters])

  const statusTabs: TabItem[] = [
    { id: 'NOW_SHOWING', label: 'Now Showing', content: null },
    { id: 'COMING_SOON', label: 'Coming Soon', content: null },
    { id: 'ALL', label: 'All Movies', content: null },
  ]

  const countHeading = selectedCity
    ? `${pageData?.totalElements ?? 0} Movies in ${selectedCity.name}`
    : `${pageData?.totalElements ?? 0} Movies`

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">Movies</h1>
          <div className="mt-1 flex flex-wrap items-center gap-2">
            <Badge variant="neutral">{countHeading}</Badge>
            {!selectedCity && (
              <button
                type="button"
                onClick={openCityModal}
                className="text-xs font-semibold text-crimson hover:underline"
              >
                Select City for local showtimes ›
              </button>
            )}
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="inline-flex rounded-xl border border-border bg-surface p-0.5" role="group" aria-label="View layout">
            <button
              type="button"
              onClick={() => setViewMode('grid')}
              aria-pressed={viewMode === 'grid'}
              className={`rounded-lg px-2.5 py-1.5 text-xs font-semibold transition-colors ${
                viewMode === 'grid' ? 'bg-crimson text-text-inverse' : 'text-text-secondary hover:text-text-primary'
              }`}
            >
              Grid
            </button>
            <button
              type="button"
              onClick={() => setViewMode('list')}
              aria-pressed={viewMode === 'list'}
              className={`rounded-lg px-2.5 py-1.5 text-xs font-semibold transition-colors ${
                viewMode === 'list' ? 'bg-crimson text-text-inverse' : 'text-text-secondary hover:text-text-primary'
              }`}
            >
              List
            </button>
          </div>
          {!isDesktopFilters && (
            <Button variant="secondary" size="sm" onClick={() => setDrawerOpen(true)}>
              Filters {activeChips.length > 0 ? `(${activeChips.length})` : ''}
            </Button>
          )}
          <div className="w-44">
            <Select
              aria-label="Sort movies"
              value={filters.sort}
              onChange={(e) =>
                updateFilters({
                  sort: e.target.value as MovieSortOption,
                  page: 0,
                })
              }
            >
              <option value="POPULARITY">Sort: Popularity</option>
              <option value="RATING_DESC">Sort: Rating</option>
              <option value="RELEASE_DESC">Sort: Release Date</option>
            </Select>
          </div>
        </div>
      </div>

      <Tabs
        items={statusTabs}
        activeId={filters.status}
        onChange={(nextStatus) =>
          updateFilters({
            status: nextStatus as MovieStatusFilter,
            page: 0,
          })
        }
        ariaLabel="Movie release status"
      />

      <FilterChips chips={activeChips} onResetAll={resetAllFilters} />

      <div className="flex gap-6">
        {isDesktopFilters && (
          <FilterSidebar
            filters={filters}
            genres={metadata?.genres ?? []}
            languages={metadata?.languages ?? []}
            formats={metadata?.formats ?? []}
            metadataLoading={metadataLoading}
            metadataError={Boolean(metadataError)}
            onChange={updateFilters}
            onResetAll={resetAllFilters}
          />
        )}

        <div className="min-w-0 flex-1 space-y-6">
          {moviesLoading ? (
            <MovieGridSkeleton count={12} columns="catalog" />
          ) : moviesError ? (
            <ErrorState
              title="Unable to load movie catalog"
              error={moviesError}
              onRetry={refetch}
            />
          ) : pageData && pageData.content.length === 0 ? (
            <EmptyState
              title="No movies match your current selection"
              description="Try clearing active filters or switching release status tabs."
              action={
                <Button variant="secondary" onClick={resetAllFilters}>
                  Reset All Filters
                </Button>
              }
            />
          ) : pageData ? (
            <>
              {compareIds.length > 0 && (
                <Card variant="elevated" padding="sm" className="flex flex-wrap items-center justify-between gap-3 border-crimson/30">
                  <div className="flex items-center gap-2 text-xs font-semibold text-text-primary">
                    <AppIcon name="film" size={15} className="text-crimson" />
                    <span>{compareIds.length}/3 movies selected for comparison</span>
                  </div>
                  <div className="flex items-center gap-2">
                    <Button
                      size="sm"
                      variant="gold"
                      disabled={compareIds.length < 2}
                      onClick={() => setCompareOpen(true)}
                    >
                      Compare ({compareIds.length})
                    </Button>
                    <Button size="sm" variant="ghost" onClick={() => setCompareIds([])}>
                      Clear
                    </Button>
                  </div>
                </Card>
              )}

              {viewMode === 'grid' ? (
                <MovieGrid
                  movies={sortMoviesByPosterQuality(pageData.content)}
                  cityName={selectedCity?.name}
                  columns="catalog"
                />
              ) : (
                <div className="space-y-3">
                  {sortMoviesByPosterQuality(pageData.content).map((movie) => {
                    const isCompared = compareIds.includes(movie.id)
                    return (
                      <Card key={movie.id} padding="sm" className="cp-card-lift flex flex-col gap-4 sm:flex-row sm:items-center">
                        <Link to={`/movies/${movie.id}`} className="w-24 shrink-0 overflow-hidden rounded-xl">
                          <PosterImage
                            src={movie.posterUrl}
                            title={movie.title}
                            aspect="poster"
                            isDemo={movie.metadataSource === 'DEMO'}
                          />
                        </Link>
                        <div className="min-w-0 flex-1 space-y-2">
                          <div className="flex flex-wrap items-center gap-2">
                            <Link to={`/movies/${movie.id}`} className="font-display text-lg font-bold text-text-primary hover:text-crimson">
                              {movie.title}
                            </Link>
                            {movie.certification && <Badge variant="neutral">{movie.certification}</Badge>}
                          </div>
                          <div className="flex flex-wrap items-center gap-3 text-xs text-text-secondary">
                            <RatingBadge rating={movie.rating} votesCount={movie.votesCount} />
                            <span>{formatDuration(movie.durationMinutes)}</span>
                            <span>{movie.genres.join(', ')}</span>
                          </div>
                          <p className="text-xs text-text-muted">
                            {movie.languages.join(' · ')} {movie.formats.length > 0 ? `• ${movie.formats.join(', ')}` : ''}
                          </p>
                        </div>
                        <div className="flex shrink-0 flex-wrap items-center gap-2">
                          <button
                            type="button"
                            onClick={() =>
                              setCompareIds((prev) =>
                                prev.includes(movie.id)
                                  ? prev.filter((id) => id !== movie.id)
                                  : prev.length < 3
                                    ? [...prev, movie.id]
                                    : prev,
                              )
                            }
                            aria-pressed={isCompared}
                            className={`rounded-xl border px-3 py-1.5 text-xs font-semibold transition-colors ${
                              isCompared
                                ? 'border-[var(--color-gold)] bg-[var(--color-gold)]/15 text-[var(--color-gold)]'
                                : 'border-border bg-surface-subtle text-text-secondary hover:text-text-primary'
                            }`}
                          >
                            {isCompared ? '✓ Compare' : '+ Compare'}
                          </button>
                          <TrailerButton
                            movieTitle={movie.title}
                            trailerWatchUrl={movie.trailerWatchUrl}
                            trailerSearchUrl={movie.trailerSearchUrl}
                            size="sm"
                          />
                          <Link
                            to={`/movies/${movie.id}`}
                            className="inline-flex h-8 items-center rounded-xl bg-crimson px-3 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
                          >
                            Book Now
                          </Link>
                        </div>
                      </Card>
                    )
                  })}
                </div>
              )}

              <Pagination
                page={pageData.page}
                totalPages={pageData.totalPages}
                totalElements={pageData.totalElements}
                onPageChange={(nextPage) => updateFilters({ page: nextPage })}
              />

              <Modal
                open={compareOpen}
                onClose={() => setCompareOpen(false)}
                title="Compare Movies"
                size="lg"
              >
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead>
                      <tr className="border-b border-border text-text-muted">
                        <th className="py-2 pr-3 font-semibold">Attribute</th>
                        {pageData.content
                          .filter((m) => compareIds.includes(m.id))
                          .map((m) => (
                            <th key={m.id} className="py-2 px-3 font-display text-sm font-bold text-text-primary">
                              {m.title}
                            </th>
                          ))}
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-border text-text-secondary">
                      <tr>
                        <td className="py-2 pr-3 font-semibold text-text-muted">Rating</td>
                        {pageData.content.filter((m) => compareIds.includes(m.id)).map((m) => (
                          <td key={m.id} className="py-2 px-3">{m.rating ? `${m.rating.toFixed(1)}/10` : 'New'}</td>
                        ))}
                      </tr>
                      <tr>
                        <td className="py-2 pr-3 font-semibold text-text-muted">Runtime</td>
                        {pageData.content.filter((m) => compareIds.includes(m.id)).map((m) => (
                          <td key={m.id} className="py-2 px-3">{formatDuration(m.durationMinutes)}</td>
                        ))}
                      </tr>
                      <tr>
                        <td className="py-2 pr-3 font-semibold text-text-muted">Certification</td>
                        {pageData.content.filter((m) => compareIds.includes(m.id)).map((m) => (
                          <td key={m.id} className="py-2 px-3">{m.certification || '—'}</td>
                        ))}
                      </tr>
                      <tr>
                        <td className="py-2 pr-3 font-semibold text-text-muted">Genres</td>
                        {pageData.content.filter((m) => compareIds.includes(m.id)).map((m) => (
                          <td key={m.id} className="py-2 px-3">{m.genres.join(', ') || '—'}</td>
                        ))}
                      </tr>
                      <tr>
                        <td className="py-2 pr-3 font-semibold text-text-muted">Languages</td>
                        {pageData.content.filter((m) => compareIds.includes(m.id)).map((m) => (
                          <td key={m.id} className="py-2 px-3">{m.languages.join(', ') || '—'}</td>
                        ))}
                      </tr>
                      <tr>
                        <td className="py-2 pr-3 font-semibold text-text-muted">Formats</td>
                        {pageData.content.filter((m) => compareIds.includes(m.id)).map((m) => (
                          <td key={m.id} className="py-2 px-3">{m.formats.join(', ') || '—'}</td>
                        ))}
                      </tr>
                    </tbody>
                  </table>
                </div>
              </Modal>
            </>
          ) : null}
        </div>
      </div>

      {!isDesktopFilters && (
        <MobileFilterDrawer
          open={drawerOpen}
          onClose={() => setDrawerOpen(false)}
          filters={filters}
          genres={metadata?.genres ?? []}
          languages={metadata?.languages ?? []}
          formats={metadata?.formats ?? []}
          metadataLoading={metadataLoading}
          metadataError={Boolean(metadataError)}
          onChange={updateFilters}
          onResetAll={resetAllFilters}
          onApply={(draft) => updateFilters({ ...draft, page: 0 })}
        />
      )}
    </div>
  )
}

export default MoviesCatalogPage
