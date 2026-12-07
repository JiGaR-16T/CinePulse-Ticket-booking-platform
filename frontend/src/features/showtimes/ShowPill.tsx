import { cn } from '../../lib/classNames'
import { formatShowDateAndTime } from '../../lib/date'
import { formatInr } from '../../lib/money'
import type { PublicShowSummaryDto } from '../../types'

export interface ShowPillProps {
  show: PublicShowSummaryDto
  timezone: string
  movieTitle: string
  theatreName: string
  onSelect: () => void
}

const AVAILABILITY_META = {
  GREEN: {
    border: 'border-l-4 border-l-seat-available border-border',
    label: 'Available',
    labelClass: 'text-seat-available',
  },
  AMBER: {
    border: 'border-l-4 border-l-seat-filling-fast border-border',
    label: 'Filling Fast',
    labelClass: 'text-warning',
  },
  SOLD_OUT: {
    border: 'border-l-4 border-l-seat-booked border-border',
    label: 'Sold Out',
    labelClass: 'text-text-muted',
  },
} as const

export function ShowPill({
  show,
  timezone,
  movieTitle,
  theatreName,
  onSelect,
}: ShowPillProps) {
  const isSoldOut = show.statusColor === 'SOLD_OUT' || show.availableSeats <= 0
  const meta = isSoldOut ? AVAILABILITY_META.SOLD_OUT : AVAILABILITY_META[show.statusColor]
  const { time } = formatShowDateAndTime({
    localDate: show.localDate,
    startAtLocal: show.startAtLocal,
    startAtUtc: show.startAtUtc,
    timezone,
  })

  const prices = show.tierPriceSummary ?? []
  const minPrice = prices.length > 0 ? Math.min(...prices.map((t) => t.minimumPrice)) : null
  const maxPrice = prices.length > 0 ? Math.max(...prices.map((t) => t.maximumPrice)) : null
  const priceText =
    minPrice !== null && maxPrice !== null
      ? minPrice === maxPrice
        ? formatInr(minPrice)
        : `${formatInr(minPrice)}–${formatInr(maxPrice)}`
      : null

  return (
    <button
      type="button"
      disabled={isSoldOut}
      onClick={onSelect}
      aria-label={`${movieTitle} at ${theatreName}, ${time}, ${show.formatCode} ${show.languageName}, ${meta.label}${priceText ? `, from ${priceText}` : ''}`}
      className={cn(
        'flex min-w-36 flex-col items-start rounded-lg border bg-surface px-3 py-2 text-left transition-colors',
        meta.border,
        isSoldOut
          ? 'cursor-not-allowed bg-surface-subtle opacity-65'
          : 'hover:border-crimson hover:bg-crimson-soft/40',
      )}
    >
      <div className="flex w-full items-center justify-between gap-2">
        <span className="text-sm font-bold text-text-primary">{time}</span>
        <span className={cn('text-[11px] font-semibold', meta.labelClass)}>
          {meta.label}
        </span>
      </div>
      <span className="mt-0.5 text-[11px] font-medium text-text-secondary">
        {show.formatCode} · {show.languageName}
      </span>
      {priceText && (
        <span className="mt-0.5 text-[11px] font-semibold text-text-muted tabular-nums">
          {priceText}
        </span>
      )}
    </button>
  )
}
