import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'
import type { SeatLayoutItemDto } from '../../types'

export interface SeatButtonProps {
  seat: SeatLayoutItemDto
  selected: boolean
  bestView?: boolean
  onToggle: (seat: SeatLayoutItemDto) => void
  onHover?: (seat: SeatLayoutItemDto | null) => void
  disabled?: boolean
}

export function SeatButton({
  seat,
  selected,
  bestView = false,
  onToggle,
  onHover,
  disabled = false,
}: SeatButtonProps) {
  const status = seat.effectiveStatus
  const isAvailable = status === 'AVAILABLE'
  const isDisabled = disabled || !isAvailable

  const statusText = selected
    ? 'Selected'
    : status === 'AVAILABLE'
      ? 'Available'
      : status === 'HOLD'
        ? 'Held by another customer'
        : status === 'HELD_BY_ME'
          ? 'Held by you'
          : 'Booked'

  return (
    <button
      type="button"
      disabled={isDisabled}
      data-seat-status={selected ? 'SELECTED' : status}
      aria-pressed={isAvailable ? selected : undefined}
      aria-label={`Seat ${seat.label}, ${seat.categoryName}, ${formatInr(seat.price)}, ${statusText}${bestView ? ', Best View' : ''}`}
      title={`${seat.label} · ${seat.categoryName} · ${formatInr(seat.price)} (${statusText})${bestView ? ' · Best View' : ''}`}
      onClick={() => onToggle(seat)}
      onMouseEnter={() => onHover?.(seat)}
      onFocus={() => onHover?.(seat)}
      className={cn(
        'relative inline-flex h-11 min-w-11 shrink-0 items-center justify-center rounded-xl border-2 px-1.5 text-xs font-bold transition-all focus-visible:ring-2 focus-visible:ring-crimson focus-visible:ring-offset-1',
        selected && 'scale-105 border-seat-available bg-seat-available text-text-inverse shadow-md',
        !selected &&
          status === 'AVAILABLE' &&
          bestView &&
          'border-amber-400 bg-amber-500/10 text-amber-500 hover:scale-105 hover:bg-amber-500/20',
        !selected &&
          status === 'AVAILABLE' &&
          !bestView &&
          'border-seat-available bg-surface text-seat-available hover:scale-105 hover:bg-success-bg',
        status === 'HOLD' &&
          'cursor-not-allowed border-border-strong bg-seat-hold-other/60 text-text-secondary',
        status === 'HELD_BY_ME' &&
          'cursor-not-allowed border-seat-filling-fast bg-seat-hold-mine text-warning',
        status === 'BOOKED' &&
          'cursor-not-allowed border-border bg-seat-booked text-text-muted',
      )}
    >
      {status === 'HOLD' ? (
        <span className="inline-flex items-center gap-0.5">
          <span aria-hidden="true" className="text-[10px]">
            🔒
          </span>
          <span>{seat.number}</span>
        </span>
      ) : (
        <span>{seat.number}</span>
      )}
    </button>
  )
}
