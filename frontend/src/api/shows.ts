import type { MovieWithShowsDto, SeatLayoutDto, TheatreWithShowsDto } from '../types'
import { apiClient, compactParams } from './client'

export interface MovieShowsQuery {
  cityId: number
  date: string
  formatId?: number
  languageId?: number
  minPrice?: number
  maxPrice?: number
  cancellableOnly?: boolean
}

/** Showtime discovery & seat layout API module consumed in Prompt #18. */
export async function getMovieShowsGrouped(
  movieId: number,
  query: MovieShowsQuery,
  signal?: AbortSignal,
): Promise<TheatreWithShowsDto[]> {
  const { data } = await apiClient.get<TheatreWithShowsDto[]>(
    `/shows/movie/${movieId}/grouped`,
    {
      params: compactParams(query),
      signal,
    },
  )
  return data
}

export async function getTheaterShowsGrouped(
  theaterId: number,
  date: string,
  signal?: AbortSignal,
): Promise<MovieWithShowsDto[]> {
  const { data } = await apiClient.get<MovieWithShowsDto[]>(
    `/shows/theater/${theaterId}/grouped`,
    {
      params: { date },
      signal,
    },
  )
  return data
}

export async function getShowSeatLayout(
  showId: number,
  signal?: AbortSignal,
): Promise<SeatLayoutDto> {
  const { data } = await apiClient.get<SeatLayoutDto>(`/shows/${showId}/seat-layout`, {
    signal,
  })
  return data
}
