import { type FormEvent, useState } from 'react'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import type { ApiError } from '../../types'
import { RatingInput } from './RatingInput'

export interface ReviewFormProps {
  mode: 'create' | 'edit'
  initialRating?: number
  initialComment?: string
  submitting: boolean
  serverError: ApiError | null
  notice?: string | null
  onSubmit: (payload: { rating: number; comment: string | null }) => Promise<void>
  onCancelEdit?: () => void
}

export function ReviewForm({
  mode,
  initialRating = 8,
  initialComment = '',
  submitting,
  serverError,
  notice,
  onSubmit,
  onCancelEdit,
}: ReviewFormProps) {
  const [rating, setRating] = useState<number>(initialRating)
  const [comment, setComment] = useState<string>(initialComment)
  const [clientError, setClientError] = useState<string | null>(null)

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (!Number.isInteger(rating) || rating < 1 || rating > 10) {
      setClientError('Please pick a rating from 1 to 10.')
      return
    }
    if (comment.length > 1000) {
      setClientError('Review comment must not exceed 1000 characters.')
      return
    }
    setClientError(null)
    const trimmed = comment.trim()
    await onSubmit({
      rating,
      comment: trimmed.length > 0 ? trimmed : null,
    })
  }

  return (
    <Card>
      <h3 className="text-base font-bold text-text-primary">
        {mode === 'edit' ? 'Edit Your Review' : 'Write a Review'}
      </h3>

      {notice && (
        <p role="status" className="mt-2 rounded-lg bg-warning-bg px-3 py-2 text-xs font-medium text-warning">
          {notice}
        </p>
      )}

      {serverError && (
        <p role="alert" className="mt-2 rounded-lg bg-danger-bg px-3 py-2 text-xs font-medium text-danger">
          {serverError.detail}
        </p>
      )}

      <form onSubmit={handleSubmit} className="mt-4 space-y-4">
        <fieldset
          className="space-y-1.5"
          aria-describedby={clientError ? 'review-rating-error' : undefined}
        >
          <legend className="block text-sm font-medium text-text-primary">
            Your Rating (1–10)
            <span aria-hidden="true" className="ml-0.5 text-crimson">
              *
            </span>
          </legend>
          <RatingInput value={rating} onChange={setRating} disabled={submitting} />
          {clientError && (
            <p id="review-rating-error" role="alert" className="text-xs font-medium text-danger">
              {clientError}
            </p>
          )}
        </fieldset>

        <FormField
          label="Comment (optional)"
          htmlFor="review-comment"
          hint={`${comment.length}/1000 characters`}
        >
          <textarea
            id="review-comment"
            rows={3}
            maxLength={1000}
            value={comment}
            disabled={submitting}
            onChange={(e) => setComment(e.target.value)}
            placeholder="Share what you liked about the film…"
            className="block w-full rounded-lg border border-border-strong bg-surface px-3 py-2 text-sm text-text-primary placeholder:text-text-muted"
          />
        </FormField>

        <div className="flex flex-wrap items-center gap-2">
          <Button type="submit" loading={submitting}>
            {mode === 'edit' ? 'Update Review' : 'Submit Review'}
          </Button>
          {mode === 'edit' && onCancelEdit && (
            <Button type="button" variant="secondary" onClick={onCancelEdit} disabled={submitting}>
              Cancel
            </Button>
          )}
        </div>
      </form>
    </Card>
  )
}
