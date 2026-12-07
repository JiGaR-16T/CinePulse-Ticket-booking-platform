import { useMemo } from 'react'
import { cn } from '../../lib/classNames'
import { formatCountdownMmSs } from '../../lib/format'

export interface HoldCountdownBannerProps {
  remainingSeconds: number
  expired: boolean
}

export function HoldCountdownBanner({ remainingSeconds, expired }: HoldCountdownBannerProps) {
  const isUrgent = remainingSeconds <= 120
  const formatted = formatCountdownMmSs(remainingSeconds)

  // Throttle polite announcements so screen readers are updated cleanly at checkpoints rather than every 1s
  const politeAnnouncement = useMemo(() => {
    if (expired || remainingSeconds <= 0) {
      return 'Your 10-minute seat hold has expired.'
    }
    if (remainingSeconds === 600) {
      return 'Seat hold started: 10 minutes remaining.'
    }
    if (remainingSeconds === 120 || remainingSeconds === 60 || remainingSeconds === 30 || remainingSeconds === 10) {
      return `Complete booking in ${formatCountdownMmSs(remainingSeconds)}.`
    }
    if (remainingSeconds > 120 && remainingSeconds % 60 === 0) {
      return `Complete booking in ${formatCountdownMmSs(remainingSeconds)}.`
    }
    return ''
  }, [remainingSeconds, expired])

  return (
    <div
      className={cn(
        'sticky top-14 z-30 flex items-center justify-between gap-3 rounded-xl border px-4 py-3 shadow-sm md:top-24',
        expired || isUrgent
          ? 'border-danger/35 bg-danger-bg text-danger'
          : 'border-seat-filling-fast/40 bg-warning-bg text-warning',
      )}
    >
      <div className="flex items-center gap-2 text-sm font-bold">
        <span aria-hidden="true">⏱</span>
        <span>
          {expired ? 'Seat hold expired (00:00)' : `Complete booking in ${formatted}`}
        </span>
      </div>
      <span className="text-xs font-medium">
        {expired ? 'Seats released' : 'Server-synced 10m hold'}
      </span>
      <span className="sr-only" aria-live="polite" aria-atomic="true">
        {politeAnnouncement}
      </span>
    </div>
  )
}
