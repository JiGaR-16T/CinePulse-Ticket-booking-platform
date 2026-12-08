import type {
  UpdatePreferencesRequest,
  UserPreferencesDto,
  WatchlistItemDto,
} from '../types'
import { apiClient } from './client'

export type { UpdatePreferencesRequest, UserPreferencesDto, WatchlistItemDto }

export async function getMyPreferences(signal?: AbortSignal): Promise<UserPreferencesDto> {
  const { data } = await apiClient.get<UserPreferencesDto>('/users/me/preferences', { signal })
  return data
}

export async function updateMyPreferences(
  payload: UpdatePreferencesRequest,
): Promise<UserPreferencesDto> {
  const { data } = await apiClient.put<UserPreferencesDto>('/users/me/preferences', payload)
  return data
}

export async function getMyWatchlist(signal?: AbortSignal): Promise<WatchlistItemDto[]> {
  const { data } = await apiClient.get<WatchlistItemDto[]>('/users/me/watchlist', { signal })
  return data
}

export async function addToMyWatchlist(movieId: number): Promise<WatchlistItemDto[]> {
  const { data } = await apiClient.post<WatchlistItemDto[]>(`/users/me/watchlist/${movieId}`)
  return data
}

export async function removeFromMyWatchlist(movieId: number): Promise<WatchlistItemDto[]> {
  const { data } = await apiClient.delete<WatchlistItemDto[]>(`/users/me/watchlist/${movieId}`)
  return data
}
