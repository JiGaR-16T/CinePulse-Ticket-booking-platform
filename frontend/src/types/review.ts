export interface ReviewRequest {
  rating: number
  comment?: string | null
}

export interface ReviewDto {
  id: number
  movieId: number
  reviewerName: string
  rating: number
  comment: string | null
  createdAt: string
  updatedAt: string
  mine: boolean
}

export interface AdminReviewDto {
  id: number
  movieId: number
  movieTitle: string
  userId: number
  reviewerName: string
  reviewerEmail: string
  rating: number
  comment: string | null
  createdAt: string
  updatedAt: string
}
