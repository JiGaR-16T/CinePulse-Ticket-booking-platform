import type {
  AdminMovieDto,
  AdminMovieRequest,
  AdminScreenDto,
  AdminTheaterDto,
  BulkSeatsRequest,
  BulkSeatsResponse,
  CityDto,
  CityRequest,
  FormatDto,
  FormatRequest,
  GenreDto,
  GenreRequest,
  LanguageDto,
  LanguageRequest,
  PageResponse,
  ScreenRequest,
  SeatCategoryDto,
  SeatCategoryRequest,
  SeatDto,
  SeatToggleRequest,
  TheaterRequest,
} from '../types'
import { apiClient, compactParams } from './client'

/** Admin catalog, venues, screens & seats API module consumed in Prompt #20. */
export async function listAdminCities(
  params: { search?: string; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<CityDto>> {
  const { data } = await apiClient.get<PageResponse<CityDto>>('/admin/cities', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function createAdminCity(payload: CityRequest): Promise<CityDto> {
  const { data } = await apiClient.post<CityDto>('/admin/cities', payload)
  return data
}

export async function updateAdminCity(id: number, payload: CityRequest): Promise<CityDto> {
  const { data } = await apiClient.put<CityDto>(`/admin/cities/${id}`, payload)
  return data
}

export async function deleteAdminCity(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/cities/${id}`)
}

export async function listAdminGenres(signal?: AbortSignal): Promise<GenreDto[]> {
  const { data } = await apiClient.get<GenreDto[]>('/admin/genres', { signal })
  return data
}

export async function createAdminGenre(payload: GenreRequest): Promise<GenreDto> {
  const { data } = await apiClient.post<GenreDto>('/admin/genres', payload)
  return data
}

export async function updateAdminGenre(id: number, payload: GenreRequest): Promise<GenreDto> {
  const { data } = await apiClient.put<GenreDto>(`/admin/genres/${id}`, payload)
  return data
}

export async function deleteAdminGenre(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/genres/${id}`)
}

export async function listAdminLanguages(signal?: AbortSignal): Promise<LanguageDto[]> {
  const { data } = await apiClient.get<LanguageDto[]>('/admin/languages', { signal })
  return data
}

export async function createAdminLanguage(payload: LanguageRequest): Promise<LanguageDto> {
  const { data } = await apiClient.post<LanguageDto>('/admin/languages', payload)
  return data
}

export async function updateAdminLanguage(
  id: number,
  payload: LanguageRequest,
): Promise<LanguageDto> {
  const { data } = await apiClient.put<LanguageDto>(`/admin/languages/${id}`, payload)
  return data
}

export async function deleteAdminLanguage(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/languages/${id}`)
}

export async function listAdminFormats(signal?: AbortSignal): Promise<FormatDto[]> {
  const { data } = await apiClient.get<FormatDto[]>('/admin/formats', { signal })
  return data
}

export async function createAdminFormat(payload: FormatRequest): Promise<FormatDto> {
  const { data } = await apiClient.post<FormatDto>('/admin/formats', payload)
  return data
}

export async function updateAdminFormat(
  id: number,
  payload: FormatRequest,
): Promise<FormatDto> {
  const { data } = await apiClient.put<FormatDto>(`/admin/formats/${id}`, payload)
  return data
}

export async function deleteAdminFormat(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/formats/${id}`)
}

export async function listAdminMovies(
  params: { search?: string; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminMovieDto>> {
  const { data } = await apiClient.get<PageResponse<AdminMovieDto>>('/admin/movies', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function getAdminMovie(id: number, signal?: AbortSignal): Promise<AdminMovieDto> {
  const { data } = await apiClient.get<AdminMovieDto>(`/admin/movies/${id}`, { signal })
  return data
}

export async function createAdminMovie(payload: AdminMovieRequest): Promise<AdminMovieDto> {
  const { data } = await apiClient.post<AdminMovieDto>('/admin/movies', payload)
  return data
}

export async function updateAdminMovie(
  id: number,
  payload: AdminMovieRequest,
): Promise<AdminMovieDto> {
  const { data } = await apiClient.put<AdminMovieDto>(`/admin/movies/${id}`, payload)
  return data
}

export async function deleteAdminMovie(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/movies/${id}`)
}

export async function listAdminTheaters(
  params: { cityId?: number; search?: string; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminTheaterDto>> {
  const { data } = await apiClient.get<PageResponse<AdminTheaterDto>>('/admin/theaters', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function createAdminTheater(payload: TheaterRequest): Promise<AdminTheaterDto> {
  const { data } = await apiClient.post<AdminTheaterDto>('/admin/theaters', payload)
  return data
}

export async function updateAdminTheater(
  id: number,
  payload: TheaterRequest,
): Promise<AdminTheaterDto> {
  const { data } = await apiClient.put<AdminTheaterDto>(`/admin/theaters/${id}`, payload)
  return data
}

export async function deleteAdminTheater(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/theaters/${id}`)
}

export async function listAdminScreens(
  params: { theaterId?: number; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminScreenDto>> {
  const { data } = await apiClient.get<PageResponse<AdminScreenDto>>('/admin/screens', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function createAdminScreen(payload: ScreenRequest): Promise<AdminScreenDto> {
  const { data } = await apiClient.post<AdminScreenDto>('/admin/screens', payload)
  return data
}

export async function updateAdminScreen(
  id: number,
  payload: ScreenRequest,
): Promise<AdminScreenDto> {
  const { data } = await apiClient.put<AdminScreenDto>(`/admin/screens/${id}`, payload)
  return data
}

export async function deleteAdminScreen(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/screens/${id}`)
}

export async function listAdminSeatCategories(
  signal?: AbortSignal,
): Promise<SeatCategoryDto[]> {
  const { data } = await apiClient.get<SeatCategoryDto[]>('/admin/seat-categories', {
    signal,
  })
  return data
}

export async function createAdminSeatCategory(
  payload: SeatCategoryRequest,
): Promise<SeatCategoryDto> {
  const { data } = await apiClient.post<SeatCategoryDto>('/admin/seat-categories', payload)
  return data
}

export async function updateAdminSeatCategory(
  id: number,
  payload: SeatCategoryRequest,
): Promise<SeatCategoryDto> {
  const { data } = await apiClient.put<SeatCategoryDto>(
    `/admin/seat-categories/${id}`,
    payload,
  )
  return data
}

export async function listAdminScreenSeats(
  screenId: number,
  signal?: AbortSignal,
): Promise<SeatDto[]> {
  const { data } = await apiClient.get<SeatDto[]>(`/admin/screens/${screenId}/seats`, {
    signal,
  })
  return data
}

export async function bulkGenerateAdminSeats(
  screenId: number,
  payload: BulkSeatsRequest,
): Promise<BulkSeatsResponse> {
  const { data } = await apiClient.post<BulkSeatsResponse>(
    `/admin/screens/${screenId}/seats/bulk`,
    payload,
  )
  return data
}

export async function toggleAdminSeat(
  seatId: number,
  payload: SeatToggleRequest,
): Promise<SeatDto> {
  const { data } = await apiClient.patch<SeatDto>(`/admin/seats/${seatId}`, payload)
  return data
}
