import { useCallback, useState } from 'react'
import { deleteAdminReview, listAdminMovies, listAdminReviews } from '../../api'
import { useToast } from '../../app/toast-context'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminToolbar,
  ConfirmDialog,
  JsonSafeText,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminReviewDto } from '../../types'

export function AdminReviewsPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { movieId: '', userId: '', minRating: '', maxRating: '' },
  })

  const [deleteTarget, setDeleteTarget] = useState<AdminReviewDto | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const moviesState = useAsync(
    useCallback((signal) => listAdminMovies({ page: 0, size: 50 }, signal), []),
    [],
  )

  const reviewsState = useAsync(
    useCallback(
      (signal) => {
        const parseIntOpt = (raw?: string) => {
          if (!raw) return undefined
          const n = Number.parseInt(raw, 10)
          return Number.isFinite(n) && n > 0 ? n : undefined
        }
        return listAdminReviews(
          {
            movieId: parseIntOpt(filters.movieId),
            userId: parseIntOpt(filters.userId),
            minRating: parseIntOpt(filters.minRating),
            maxRating: parseIntOpt(filters.maxRating),
            page,
            size,
          },
          signal,
        )
      },
      [filters.maxRating, filters.minRating, filters.movieId, filters.userId, page, size],
    ),
    [filters.maxRating, filters.minRating, filters.movieId, filters.userId, page, size],
  )

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return
    setDeleting(true)
    setDeleteError(null)
    try {
      await deleteAdminReview(deleteTarget.id)
      showToast({
        title: 'Review deleted',
        description: `${deleteTarget.movieTitle} rating recalculated automatically`,
        variant: 'info',
      })
      setDeleteTarget(null)
      reviewsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(formatAdminConflictMessage(apiErr, 'review'))
    } finally {
      setDeleting(false)
    }
  }

  const columns: AdminColumn<AdminReviewDto>[] = [
    {
      key: 'movie',
      header: 'Movie',
      sortable: true,
      sortValue: (row) => row.movieTitle,
      cell: (row) => <span className="font-semibold text-text-primary">{row.movieTitle}</span>,
    },
    {
      key: 'reviewer',
      header: 'Reviewer',
      cell: (row) => (
        <div className="min-w-[150px] text-xs">
          <p className="font-semibold text-text-primary">{row.reviewerName}</p>
          <p className="text-text-secondary">
            {row.reviewerEmail} (#{row.userId})
          </p>
        </div>
      ),
    },
    {
      key: 'rating',
      header: 'Rating',
      align: 'center',
      sortable: true,
      sortValue: (row) => row.rating,
      cell: (row) => <Badge variant="crimson">{row.rating} / 10</Badge>,
    },
    {
      key: 'comment',
      header: 'Comment',
      cell: (row) => (
        <div className="max-w-md text-xs text-text-primary">
          <JsonSafeText value={row.comment} />
        </div>
      ),
    },
    {
      key: 'created',
      header: 'Posted (UTC)',
      cell: (row) => (
        <span className="text-xs text-text-secondary">{formatUtcInstant(row.createdAt, 'UTC')}</span>
      ),
    },
  ]

  const hasActiveFilters = Boolean(
    filters.movieId || filters.userId || filters.minRating || filters.maxRating,
  )

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">Review Moderation</h1>
        <p className="text-sm text-text-secondary">
          Inspect customer reviews and remove policy-violating entries (deleting automatically
          recalculates movie rating &amp; votes via database trigger)
        </p>
      </div>

      <AdminToolbar hasActiveFilters={hasActiveFilters} onReset={resetFilters}>
        <div className="w-full sm:w-52">
          <label htmlFor="rev-movie-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Movie
          </label>
          <Select
            id="rev-movie-filter"
            value={filters.movieId ?? ''}
            onChange={(e) => setFilter('movieId', e.target.value)}
          >
            <option value="">All Movies</option>
            {(moviesState.data?.content ?? []).map((m) => (
              <option key={m.id} value={m.id}>
                {m.title}
              </option>
            ))}
          </Select>
        </div>

        <div className="w-full sm:w-28">
          <label htmlFor="rev-user-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            User ID
          </label>
          <Input
            id="rev-user-filter"
            type="number"
            min={1}
            placeholder="Any"
            value={filters.userId ?? ''}
            onChange={(e) => setFilter('userId', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-28">
          <label htmlFor="rev-min-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Min Rating
          </label>
          <Input
            id="rev-min-filter"
            type="number"
            min={1}
            max={10}
            placeholder="1"
            value={filters.minRating ?? ''}
            onChange={(e) => setFilter('minRating', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-28">
          <label htmlFor="rev-max-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Max Rating
          </label>
          <Input
            id="rev-max-filter"
            type="number"
            min={1}
            max={10}
            placeholder="10"
            value={filters.maxRating ?? ''}
            onChange={(e) => setFilter('maxRating', e.target.value)}
          />
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Moderated movie reviews"
        columns={columns}
        rows={reviewsState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={reviewsState.loading}
        error={reviewsState.error}
        onRetry={reviewsState.refetch}
        page={reviewsState.data?.page ?? page}
        totalPages={reviewsState.data?.totalPages ?? 1}
        totalElements={reviewsState.data?.totalElements}
        onPageChange={setPage}
        renderActions={(row) => (
          <Button
            size="sm"
            variant="danger"
            onClick={() => {
              setDeleteTarget(row)
              setDeleteError(null)
            }}
          >
            Delete
          </Button>
        )}
      />

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => !deleting && setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
        title="Delete Customer Review?"
        description={
          deleteTarget
            ? `Remove review by ${deleteTarget.reviewerName} on "${deleteTarget.movieTitle}" (${deleteTarget.rating}/10)?`
            : ''
        }
        consequence="Deletes the review row, triggers trg_reviews_sync to recalculate movies.rating and votes_count, and logs ADMIN_REVIEW_DELETE to audit_logs."
        confirmLabel="Delete Review"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminReviewsPage
