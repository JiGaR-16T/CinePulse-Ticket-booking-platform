import type { PageResponse, ReviewDto, ReviewRequest } from '../types'
import { apiClient } from './client'

/** Movie reviews API module consumed in Prompt #18. */
export async function getMovieReviews(
  movieId: number,
  page = 0,
  size = 5,
  signal?: AbortSignal,
): Promise<PageResponse<ReviewDto>> {
  const { data } = await apiClient.get<PageResponse<ReviewDto>>(
    `/movies/${movieId}/reviews`,
    {
      params: { page, size },
      signal,
    },
  )
  return data
}

export async function createMovieReview(
  movieId: number,
  payload: ReviewRequest,
): Promise<ReviewDto> {
  const { data } = await apiClient.post<ReviewDto>(
    `/movies/${movieId}/reviews`,
    payload,
  )
  return data
}

export async function updateMovieReview(
  movieId: number,
  reviewId: number,
  payload: ReviewRequest,
): Promise<ReviewDto> {
  const { data } = await apiClient.put<ReviewDto>(
    `/movies/${movieId}/reviews/${reviewId}`,
    payload,
  )
  return data
}

export async function deleteMovieReview(
  movieId: number,
  reviewId: number,
): Promise<void> {
  await apiClient.delete<void>(`/movies/${movieId}/reviews/${reviewId}`)
}
