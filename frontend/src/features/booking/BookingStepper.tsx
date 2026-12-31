import { useEffect, useRef } from 'react'
import { cn } from '../../lib/classNames'

export type BookingStepId =
  | 'showtime'
  | 'seats'
  | 'food'
  | 'review'
  | 'payment'
  | 'confirmation'
  | 'ticket'

const BOOKING_STEPS: ReadonlyArray<{ id: BookingStepId; label: string }> = [
  { id: 'showtime', label: 'Showtime' },
  { id: 'seats', label: 'Seats' },
  { id: 'food', label: 'Grab a Bite' },
  { id: 'review', label: 'Review & Offer' },
  { id: 'payment', label: 'Payment' },
  { id: 'confirmation', label: 'Confirmation' },
  { id: 'ticket', label: 'Ticket' },
]

export interface BookingStepperProps {
  currentStep: BookingStepId
  className?: string
}

export function BookingStepper({ currentStep, className }: BookingStepperProps) {
  const activeIndex = BOOKING_STEPS.findIndex((s) => s.id === currentStep)
  const activeStepRef = useRef<HTMLLIElement | null>(null)

  useEffect(() => {
    const el = activeStepRef.current
    if (el && typeof el.scrollIntoView === 'function') {
      el.scrollIntoView({ behavior: 'smooth', inline: 'center', block: 'nearest' })
    }
  }, [currentStep])

  return (
    <nav
      aria-label="Booking progress"
      className={cn(
        'no-print no-scrollbar overflow-x-auto rounded-2xl border border-border bg-surface px-3 py-2.5 shadow-xs',
        className,
      )}
    >
      <ol className="flex min-w-max items-center justify-between gap-2 sm:gap-3">
        {BOOKING_STEPS.map((step, index) => {
          const isCompleted = index < activeIndex
          const isActive = index === activeIndex

          return (
            <li
              key={step.id}
              ref={isActive ? activeStepRef : null}
              aria-current={isActive ? 'step' : undefined}
              className="flex items-center gap-2"
            >
              <span
                className={cn(
                  'inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-[11px] font-bold transition-colors',
                  isCompleted && 'bg-seat-available text-text-inverse',
                  isActive && 'bg-crimson text-text-inverse ring-2 ring-crimson/30',
                  !isCompleted && !isActive && 'bg-surface-subtle text-text-muted',
                )}
              >
                {isCompleted ? '✓' : index + 1}
              </span>
              <span
                className={cn(
                  'text-xs font-semibold whitespace-nowrap',
                  isActive
                    ? 'text-text-primary'
                    : isCompleted
                      ? 'text-seat-available'
                      : 'text-text-muted',
                )}
              >
                {step.label}
              </span>
              {index < BOOKING_STEPS.length - 1 && (
                <span
                  aria-hidden="true"
                  className={cn(
                    'ml-1 hidden h-px w-4 sm:inline-block md:w-6',
                    isCompleted ? 'bg-seat-available' : 'bg-border-strong',
                  )}
                />
              )}
            </li>
          )
        })}
      </ol>
    </nav>
  )
}
