import { useState } from 'react'
import { Badge } from '../../components/ui/Badge'
import { BottomSheet } from '../../components/ui/BottomSheet'
import { Button } from '../../components/ui/Button'
import { Modal } from '../../components/ui/Modal'
import { useMediaQuery } from '../../hooks/useMediaQuery'
import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'
import type { StartSeatSelectionPayload } from './seatSelection'

export interface SeatQuantityModalProps {
  open: boolean
  show: StartSeatSelectionPayload | null
  onClose: () => void
  onConfirm: (count: number) => void
}

const SEAT_COUNTS = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10] as const

function clampDefaultCount(availableSeats: number, preferred?: number): number {
  const maxSelectable = Math.max(0, Math.min(10, availableSeats))
  if (maxSelectable <= 0) return 1
  return Math.max(1, Math.min(maxSelectable, preferred ?? 2))
}

function SeatQuantityContent({
  show,
  onConfirm,
  onClose,
}: {
  show: StartSeatSelectionPayload
  onConfirm: (count: number) => void
  onClose: () => void
}) {
  const maxSelectable = Math.max(0, Math.min(10, show.availableSeats))
  const [selectedCount, setSelectedCount] = useState<number>(() =>
    clampDefaultCount(show.availableSeats, show.initialCount),
  )

  const handleConfirm = () => {
    if (maxSelectable <= 0) return
    const bounded = Math.max(1, Math.min(maxSelectable, selectedCount))
    onConfirm(bounded)
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-text-secondary">
        <div>
          <p className="font-semibold text-text-primary">{show.movieTitle}</p>
          <p>{show.theatreName}</p>
        </div>
        <Badge variant={show.availableSeats <= 20 ? 'warning' : 'success'}>
          {show.availableSeats <= 0
            ? 'Sold Out'
            : show.availableSeats <= 20
              ? 'Filling Fast'
              : 'Available'}
        </Badge>
      </div>

      {/* Visual seat count preview */}
      <div className="flex flex-col items-center justify-center rounded-xl border border-border bg-surface-subtle py-4">
        <div className="flex flex-wrap items-center justify-center gap-1.5" aria-hidden="true">
          {Array.from({ length: Math.max(1, selectedCount) }).map((_, idx) => (
            <span
              key={idx}
              className="inline-flex h-7 w-7 items-center justify-center rounded-t-lg border-2 border-seat-available bg-surface text-[10px] font-bold text-seat-available"
            >
              {idx + 1}
            </span>
          ))}
        </div>
        <p className="mt-2 text-xs font-semibold text-text-primary">
          {selectedCount} {selectedCount === 1 ? 'Ticket' : 'Tickets'}
        </p>
      </div>

      <div>
        <p className="mb-2 text-xs font-semibold text-text-secondary uppercase">
          Choose Number of Seats (1–10)
        </p>
        <div className="grid grid-cols-5 gap-2" role="group" aria-label="Seat count">
          {SEAT_COUNTS.map((count) => {
            const disabled = count > maxSelectable
            const active = selectedCount === count && !disabled
            return (
              <button
                key={count}
                type="button"
                disabled={disabled}
                aria-pressed={active}
                onClick={() => setSelectedCount(count)}
                className={cn(
                  'h-10 rounded-full border text-sm font-bold transition-colors',
                  'disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-text-muted disabled:opacity-50',
                  active
                    ? 'border-crimson bg-crimson text-text-inverse'
                    : 'border-border-strong bg-surface text-text-primary hover:border-crimson',
                )}
              >
                {count}
              </button>
            )
          })}
        </div>
      </div>

      {show.availableSeats > 0 && show.availableSeats < 10 && (
        <p role="status" className="rounded-lg bg-warning-bg px-3 py-2 text-xs font-medium text-warning">
          Only {show.availableSeats} {show.availableSeats === 1 ? 'seat' : 'seats'} remaining for this show
        </p>
      )}

      {show.availableSeats <= 0 && (
        <p role="alert" className="rounded-lg bg-danger-bg px-3 py-2 text-xs font-medium text-danger">
          No seats remaining for this show. Please pick another showtime.
        </p>
      )}

      {show.tierPriceSummary.length > 0 && (
        <div className="rounded-xl border border-border bg-surface p-3">
          <p className="mb-2 text-xs font-bold tracking-wide text-text-secondary uppercase">
            Ticket Tiers (Server Frozen Prices)
          </p>
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            {show.tierPriceSummary.map((tier) => (
              <div
                key={tier.category}
                className="rounded-lg border border-border bg-surface-subtle px-2.5 py-2 text-center"
              >
                <p className="text-[11px] font-bold text-text-secondary">{tier.category}</p>
                <p className="mt-0.5 text-xs font-extrabold text-text-primary tabular-nums">
                  {tier.minimumPrice === tier.maximumPrice
                    ? formatInr(tier.minimumPrice)
                    : `${formatInr(tier.minimumPrice)}–${formatInr(tier.maximumPrice)}`}
                </p>
              </div>
            ))}
          </div>
        </div>
      )}

      <div className="flex items-center justify-end gap-2 pt-1">
        <Button variant="secondary" onClick={onClose}>
          Cancel
        </Button>
        <Button onClick={handleConfirm} disabled={maxSelectable <= 0} className="flex-1 sm:flex-none">
          Select Seats
        </Button>
      </div>
    </div>
  )
}

export function SeatQuantityModal({ open, show, onClose, onConfirm }: SeatQuantityModalProps) {
  const isDesktop = useMediaQuery('(min-width: 768px)')

  if (!open || !show) return null

  const body = (
    <SeatQuantityContent
      key={`${show.showId}-${show.initialCount ?? 'd'}-${show.availableSeats}`}
      show={show}
      onClose={onClose}
      onConfirm={onConfirm}
    />
  )

  if (isDesktop) {
    return (
      <Modal open={open} onClose={onClose} title="How many seats?" panelClassName="max-w-[440px]">
        {body}
      </Modal>
    )
  }

  return (
    <BottomSheet open={open} onClose={onClose} title="How many seats?">
      {body}
    </BottomSheet>
  )
}
