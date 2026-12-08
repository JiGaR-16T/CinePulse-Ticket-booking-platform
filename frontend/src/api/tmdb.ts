import type {
  TmdbImportResponse,
  TmdbMovieDetailDto,
  TmdbMovieSummaryDto,
  TmdbStatusDto,
  TmdbSyncRequest,
  TmdbSyncResponse,
} from '../types'
import { apiClient, compactParams } from './client'

export async function getTmdbStatus(): Promise<TmdbStatusDto> {
  const { data } = await apiClient.get<TmdbStatusDto>('/tmdb/status')
  return data
}

export async function getTmdbMoviesByCategory(
  category: 'now_playing' | 'upcoming' | 'popular' | 'top_rated' | 'trending',
  page = 1,
  region = 'IN',
): Promise<TmdbMovieSummaryDto[]> {
  const { data } = await apiClient.get<TmdbMovieSummaryDto[]>(`/tmdb/movies/${category}`, {
    params: compactParams({ page, region }),
  })
  return data
}

export async function searchTmdbMovies(
  query: string,
  page = 1,
): Promise<TmdbMovieSummaryDto[]> {
  const { data } = await apiClient.get<TmdbMovieSummaryDto[]>('/tmdb/search', {
    params: compactParams({ query, page }),
  })
  return data
}

export async function getTmdbMovieDetail(tmdbId: number): Promise<TmdbMovieDetailDto> {
  const { data } = await apiClient.get<TmdbMovieDetailDto>(`/tmdb/movie/${tmdbId}`)
  return data
}

export async function syncTmdbCatalog(
  payload: TmdbSyncRequest = {},
): Promise<TmdbSyncResponse> {
  const { data } = await apiClient.post<TmdbSyncResponse>('/admin/tmdb/sync', payload)
  return data
}

export async function importTmdbCatalog(pages = 2): Promise<TmdbImportResponse> {
  const { data } = await apiClient.post<TmdbImportResponse>('/admin/catalog/import', null, {
    params: { pages },
  })
  return data
}
