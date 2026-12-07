import { DateTimeDisplay } from '../../components/common/DateTimeDisplay'
import { EmptyState } from '../../components/common/EmptyState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Pagination } from '../../components/ui/Pagination'
import type { PageResponse, ReviewDto } from '../../types'

export interface ReviewListProps {
  pageData: PageResponse<ReviewDto>
  onPageChange: (page: number) => void
  onEditOwn: (review: ReviewDto) => void
  onDeleteOwn: (reviewId: number) => void
  deletingId?: number | null
}

export function ReviewList({
  pageData,
  onPageChange,
  onEditOwn,
  onDeleteOwn,
  deletingId,
}: ReviewListProps) {
  if (pageData.content.length === 0) {
    return (
      <EmptyState
        title="No audience reviews yet"
        description="No audience reviews yet — be the first to rate this film!"
      />
    )
  }

  return (
    <div className="space-y-4">
      <div className="space-y-3">
        {pageData.content.map((review) => (
          <Card key={review.id} padding="sm" className="space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <span className="text-sm font-bold text-text-primary">
                  {review.reviewerName}
                </span>
                {review.mine && <Badge variant="crimson">Your Review</Badge>}
              </div>
              <Badge variant="success">★ {review.rating}/10</Badge>
            </div>

            {review.comment && (
              <p className="text-sm text-text-primary">{review.comment}</p>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2 pt-1 text-xs text-text-muted">
              <DateTimeDisplay isoUtc={review.updatedAt || review.createdAt} mode="instant" />
              {review.mine && (
                <div className="flex items-center gap-2">
                  <Button
                    size="sm"
                    variant="secondary"
                    onClick={() => onEditOwn(review)}
                  >
                    Edit
                  </Button>
                  <Button
                    size="sm"
                    variant="danger"
                    loading={deletingId === review.id}
                    onClick={() => onDeleteOwn(review.id)}
                  >
                    Delete Own Review
                  </Button>
                </div>
              )}
            </div>
          </Card>
        ))}
      </div>

      <Pagination
        page={pageData.page}
        totalPages={pageData.totalPages}
        totalElements={pageData.totalElements}
        onPageChange={onPageChange}
      />
    </div>
  )
}
