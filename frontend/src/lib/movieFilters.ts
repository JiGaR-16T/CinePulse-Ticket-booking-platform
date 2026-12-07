import type { MovieSortOption, MovieStatusFilter } from '../types'

export interface CatalogFilterState {
  status: MovieStatusFilter
  genreId?: number
  languageId?: number
  formatId?: number
  title?: string
  minRating?: number
  sort: MovieSortOption
  page: number
}

const VALID_STATUSES: ReadonlySet<MovieStatusFilter> = new Set([
  'NOW_SHOWING',
  'COMING_SOON',
  'ALL',
])

const VALID_SORTS: ReadonlySet<MovieSortOption> = new Set([
  'POPULARITY',
  'RATING_DESC',
  'RELEASE_DESC',
])

function parsePositiveInt(raw: string | null): number | undefined {
  if (!raw || !/^\d+$/.test(raw.trim())) return undefined
  const num = Number.parseInt(raw.trim(), 10)
  return Number.isSafeInteger(num) && num > 0 ? num : undefined
}

function parseNonNegativeInt(raw: string | null, fallback = 0): number {
  if (!raw || !/^\d+$/.test(raw.trim())) return fallback
  const num = Number.parseInt(raw.trim(), 10)
  return Number.isSafeInteger(num) && num >= 0 ? num : fallback
}

function parseMinRating(raw: string | null): number | undefined {
  if (!raw) return undefined
  const num = Number(raw.trim())
  if (!Number.isFinite(num) || num < 0 || num > 10) return undefined
  return Math.round(num * 10) / 10
}

export function parseCatalogFilters(searchParams: URLSearchParams): CatalogFilterState {
  const rawTitle = searchParams.get('title')?.trim()
  const title = rawTitle && rawTitle.length > 0 ? rawTitle.slice(0, 100) : undefined

  const rawStatus = searchParams.get('status')?.trim().toUpperCase() as
    | MovieStatusFilter
    | undefined
  const defaultStatus: MovieStatusFilter = title ? 'ALL' : 'NOW_SHOWING'
  const status = rawStatus && VALID_STATUSES.has(rawStatus) ? rawStatus : defaultStatus

  const rawSort = searchParams.get('sort')?.trim().toUpperCase() as
    | MovieSortOption
    | undefined
  const sort = rawSort && VALID_SORTS.has(rawSort) ? rawSort : 'POPULARITY'

  return {
    status,
    genreId: parsePositiveInt(searchParams.get('genreId')),
    languageId: parsePositiveInt(searchParams.get('languageId')),
    formatId: parsePositiveInt(searchParams.get('formatId')),
    title,
    minRating: parseMinRating(searchParams.get('minRating')),
    sort,
    page: parseNonNegativeInt(searchParams.get('page'), 0),
  }
}

export function serializeCatalogFilters(filters: CatalogFilterState): URLSearchParams {
  const params = new URLSearchParams()
  if (filters.status && filters.status !== 'NOW_SHOWING') {
    params.set('status', filters.status)
  } else if (filters.title && filters.status === 'NOW_SHOWING') {
    params.set('status', 'NOW_SHOWING')
  }
  if (filters.genreId) params.set('genreId', String(filters.genreId))
  if (filters.languageId) params.set('languageId', String(filters.languageId))
  if (filters.formatId) params.set('formatId', String(filters.formatId))
  if (filters.title) params.set('title', filters.title)
  if (filters.minRating !== undefined) params.set('minRating', String(filters.minRating))
  if (filters.sort && filters.sort !== 'POPULARITY') {
    params.set('sort', filters.sort)
  }
  if (filters.page > 0) {
    params.set('page', String(filters.page))
  }
  return params
}
