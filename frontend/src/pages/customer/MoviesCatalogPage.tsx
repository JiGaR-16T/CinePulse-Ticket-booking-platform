import { useCallback, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { filterMovies, getFormats, getGenres, getLanguages } from '../../api'
import { useCity } from '../../app/city-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { Tabs, type TabItem } from '../../components/ui/Tabs'
import { type ActiveFilterChip, FilterChips } from '../../features/discovery/FilterChips'
import { FilterSidebar, MobileFilterDrawer } from '../../features/discovery/FilterSidebar'
import { MovieGrid, MovieGridSkeleton } from '../../features/discovery/MovieGrid'
import { useAsync } from '../../hooks/useAsync'
import { useMediaQuery } from '../../hooks/useMediaQuery'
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

        <div className="flex items-center gap-2">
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
              <MovieGrid
                movies={pageData.content}
                cityName={selectedCity?.name}
                columns="catalog"
              />
              <Pagination
                page={pageData.page}
                totalPages={pageData.totalPages}
                totalElements={pageData.totalElements}
                onPageChange={(nextPage) => updateFilters({ page: nextPage })}
              />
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
