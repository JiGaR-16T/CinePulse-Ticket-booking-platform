import { Badge } from '../../components/ui/Badge'
import { formatInr } from '../../lib/money'
import type { SeatLayoutItemDto, SeatTierDto } from '../../types'
import { SeatButton } from './SeatButton'

export function SeatLegend() {
  return (
    <div
      aria-label="Seat status legend"
      className="flex flex-wrap items-center justify-center gap-4 rounded-xl border border-border bg-surface px-4 py-2.5 text-xs text-text-secondary"
    >
      <span className="inline-flex items-center gap-1.5">
        <span
          aria-hidden="true"
          className="h-4 w-4 rounded border-2 border-seat-available bg-surface"
        />
        <span>Available</span>
      </span>
      <span className="inline-flex items-center gap-1.5">
        <span
          aria-hidden="true"
          className="h-4 w-4 rounded border-2 border-seat-available bg-seat-available"
        />
        <span>Selected</span>
      </span>
      <span className="inline-flex items-center gap-1.5">
        <span
          aria-hidden="true"
          className="inline-flex h-4 w-4 items-center justify-center rounded border-2 border-border-strong bg-seat-hold-other/60 text-[9px]"
        >
          🔒
        </span>
        <span>Hold (Other)</span>
      </span>
      <span className="inline-flex items-center gap-1.5">
        <span
          aria-hidden="true"
          className="h-4 w-4 rounded border-2 border-seat-filling-fast bg-seat-hold-mine"
        />
        <span>Held by Me</span>
      </span>
      <span className="inline-flex items-center gap-1.5">
        <span
          aria-hidden="true"
          className="h-4 w-4 rounded border-2 border-border bg-seat-booked"
        />
        <span>Booked</span>
      </span>
    </div>
  )
}

export function ScreenCurveIndicator() {
  return (
    <div className="mx-auto mt-8 flex max-w-lg flex-col items-center">
      <div
        aria-hidden="true"
        className="h-5 w-full rounded-t-full bg-gradient-to-b from-crimson/20 to-transparent blur-sm"
      />
      <svg
        viewBox="0 0 360 32"
        className="h-7 w-full text-crimson drop-shadow-[0_0_10px_var(--color-crimson)]"
        fill="none"
        aria-hidden="true"
      >
        <path
          d="M 16 26 Q 180 2 344 26"
          stroke="currentColor"
          strokeWidth="4.5"
          strokeLinecap="round"
        />
      </svg>
      <p className="text-xs font-medium tracking-wide text-text-secondary">
        All eyes this way please!
      </p>
    </div>
  )
}

export interface SeatTierSectionProps {
  tier: SeatTierDto
  seats: SeatLayoutItemDto[]
  selectedIds: ReadonlySet<number>
  onToggleSeat: (seat: SeatLayoutItemDto) => void
  disabled?: boolean
}

export function SeatTierSection({
  tier,
  seats,
  selectedIds,
  onToggleSeat,
  disabled = false,
}: SeatTierSectionProps) {
  const rowsMap = new Map<string, SeatLayoutItemDto[]>()
  for (const seat of seats) {
    const existing = rowsMap.get(seat.row)
    if (existing) {
      existing.push(seat)
    } else {
      rowsMap.set(seat.row, [seat])
    }
  }

  const orderedRows = Array.from(rowsMap.entries()).map(([rowLabel, rowSeats]) => [
    rowLabel,
    [...rowSeats].sort((a, b) => a.column - b.column),
  ] as const)

  return (
    <section aria-label={`${tier.name} section`} className="space-y-2.5">
      <div className="flex items-center justify-between border-b border-border pb-1.5">
        <h2 className="text-xs font-bold tracking-wide text-text-secondary uppercase">
          {tier.name} — {formatInr(tier.price)}
        </h2>
        <Badge variant="neutral">
          {seats.filter((s) => s.effectiveStatus === 'AVAILABLE').length} available
        </Badge>
      </div>

      <div className="space-y-2">
        {orderedRows.map(([rowLabel, rowSeats]) => (
          <div key={rowLabel} className="flex items-center gap-2">
            <span
              aria-hidden="true"
              className="sticky left-0 z-10 inline-flex h-11 w-7 shrink-0 items-center justify-center rounded bg-surface-subtle text-xs font-bold text-text-secondary"
            >
              {rowLabel}
            </span>
            <div className="flex items-center gap-1.5">
              {rowSeats.map((seat, idx) => {
                const prevCol = idx > 0 ? rowSeats[idx - 1].column : seat.column
                const hasAisleGap = idx > 0 && seat.column - prevCol > 1
                return (
                  <div key={seat.seatId} className="flex items-center gap-1.5">
                    {hasAisleGap && <span aria-hidden="true" className="w-5 shrink-0" />}
                    <SeatButton
                      seat={seat}
                      selected={selectedIds.has(seat.seatId)}
                      onToggle={onToggleSeat}
                      disabled={disabled}
                    />
                  </div>
                )
              })}
            </div>
          </div>
        ))}
      </div>
    </section>
  )
}
