import { cn } from '../../lib/classNames'
import { formatCompactCount } from '../../lib/format'

export interface RatingBadgeProps {
  rating: number | null | undefined
  votesCount?: number | null
  variant?: 'bar' | 'pill'
  className?: string
}

export function RatingBadge({
  rating,
  votesCount,
  variant = 'pill',
  className,
}: RatingBadgeProps) {
  const hasRating = rating !== null && rating !== undefined && Number.isFinite(rating) && rating > 0
  const formattedVotes = formatCompactCount(votesCount)

  return (
    <div
      className={cn(
        'inline-flex items-center gap-1.5 text-xs font-semibold',
        variant === 'bar'
          ? 'w-full rounded-b-lg bg-slate-subnav px-2.5 py-1.5 text-text-inverse'
          : 'rounded-full bg-surface-subtle px-2.5 py-1 text-text-primary border border-border',
        className,
      )}
    >
      <span aria-hidden="true" className="text-crimson">
        ★
      </span>
      {hasRating ? (
        <span>{Number(rating).toFixed(1)}/10</span>
      ) : (
        <span className="text-text-muted">New</span>
      )}
      {votesCount !== undefined && votesCount !== null && votesCount > 0 && (
        <span className={variant === 'bar' ? 'text-text-inverse/75' : 'text-text-secondary'}>
          ({formattedVotes} Votes)
        </span>
      )}
    </div>
  )
}
