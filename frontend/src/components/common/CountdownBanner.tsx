import type { ReactNode } from 'react'
import { useServerCountdown } from '../../hooks/useServerCountdown'
import { cn } from '../../lib/classNames'
import { formatCountdownMmSs } from '../../lib/format'

export interface CountdownBannerProps {
  holdExpiresAt: string | null | undefined
  serverTime: string | null | undefined
  label?: string
  expiredLabel?: string
  action?: ReactNode
  className?: string
}

export function CountdownBanner({
  holdExpiresAt,
  serverTime,
  label = 'Seats held for',
  expiredLabel = 'Seat hold expired',
  action,
  className,
}: CountdownBannerProps) {
  const { remainingSeconds, expired } = useServerCountdown(holdExpiresAt, serverTime)
  const isUrgent = !expired && remainingSeconds <= 120

  return (
    <div
      role="timer"
      aria-live="polite"
      className={cn(
        'flex flex-wrap items-center justify-between gap-3 rounded-lg px-4 py-2.5 text-sm font-medium',
        expired
          ? 'border border-danger/30 bg-danger-bg text-danger'
          : isUrgent
            ? 'border border-seat-filling-fast/40 bg-warning-bg text-warning'
            : 'bg-slate-header text-text-inverse',
        className,
      )}
    >
      <div className="flex items-center gap-2">
        <span>{expired ? expiredLabel : label}</span>
        {!expired && (
          <span className="rounded bg-black/20 px-2 py-0.5 font-mono text-sm font-bold tabular-nums">
            {formatCountdownMmSs(remainingSeconds)}
          </span>
        )}
      </div>
      {action && <div>{action}</div>}
    </div>
  )
}
