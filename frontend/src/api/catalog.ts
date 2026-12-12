import type {
  BookingWindowDto,
  CityDto,
  FormatDto,
  GenreDto,
  LanguageDto,
  MovieCardDto,
  MovieDetailDto,
  MovieSortOption,
  MovieStatusFilter,
  PageResponse,
  TheaterSummaryDto,
} from '../types'
import { apiClient, compactParams } from './client'

export interface FilterMoviesParams {
  cityId?: number
  status?: MovieStatusFilter
  genreId?: number
  languageId?: number
  formatId?: number
  title?: string
  minRating?: number
  sort?: MovieSortOption
  page?: number
  size?: number
}

/** Public catalog API module consumed by CitySelectorModal and Prompts #18-#19. */
export async function getBookingWindow(signal?: AbortSignal): Promise<BookingWindowDto> {
  const { data } = await apiClient.get<BookingWindowDto>('/config/booking-window', { signal })
  return data
}

export async function getCities(search?: string): Promise<CityDto[]> {
  const { data } = await apiClient.get<CityDto[]>('/cities', {
    params: compactParams({ search }),
  })
  return data
}

export async function getGenres(): Promise<GenreDto[]> {
  const { data } = await apiClient.get<GenreDto[]>('/genres')
  return data
}

export async function getLanguages(): Promise<LanguageDto[]> {
  const { data } = await apiClient.get<LanguageDto[]>('/languages')
  return data
}

export async function getFormats(): Promise<FormatDto[]> {
  const { data } = await apiClient.get<FormatDto[]>('/formats')
  return data
}

export async function filterMovies(
  params: FilterMoviesParams = {},
  signal?: AbortSignal,
): Promise<PageResponse<MovieCardDto>> {
  const { data } = await apiClient.get<PageResponse<MovieCardDto>>('/movies/filter', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function getMovieDetail(
  movieId: number,
  cityId?: number,
  signal?: AbortSignal,
): Promise<MovieDetailDto> {
  const { data } = await apiClient.get<MovieDetailDto>(`/movies/${movieId}`, {
    params: compactParams({ cityId }),
    signal,
  })
  return data
}

export async function getTheatersByCity(
  cityId: number,
  search?: string,
  signal?: AbortSignal,
): Promise<TheaterSummaryDto[]> {
  const { data } = await apiClient.get<TheaterSummaryDto[]>(`/theaters/city/${cityId}`, {
    params: compactParams({ search }),
    signal,
  })
  return data
}
