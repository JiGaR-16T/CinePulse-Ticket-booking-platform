import type { ReactNode } from 'react'
import { cn } from '../../lib/classNames'

export type BadgeVariant = 'neutral' | 'crimson' | 'success' | 'warning' | 'danger' | 'info'

export interface BadgeProps {
  variant?: BadgeVariant
  children: ReactNode
  className?: string
}

const VARIANT_CLASSES: Record<BadgeVariant, string> = {
  neutral: 'bg-surface-subtle text-text-secondary border-border',
  crimson: 'bg-crimson-soft text-crimson border-crimson/25',
  success: 'bg-success-bg text-success border-seat-available/30',
  warning: 'bg-warning-bg text-warning border-seat-filling-fast/35',
  danger: 'bg-danger-bg text-danger border-danger/30',
  info: 'bg-info-bg text-info border-info/25',
}

export function Badge({ variant = 'neutral', children, className }: BadgeProps) {
  return (
    <span
      className={cn(
        'inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-semibold',
        VARIANT_CLASSES[variant],
        className,
      )}
    >
      {children}
    </span>
  )
}

const STATUS_VARIANT_MAP: Record<string, BadgeVariant> = {
  CONFIRMED: 'success',
  SUCCESS: 'success',
  ACTIVE: 'success',
  PROCESSED: 'success',
  DELIVERED: 'success',
  READ: 'success',
  AVAILABLE: 'success',
  SCHEDULED: 'success',
  SENT: 'info',
  ACCEPTED_BY_PROVIDER: 'info',
  USED: 'info',
  HOLD: 'warning',
  PENDING: 'warning',
  INITIATED: 'warning',
  QUEUED: 'warning',
  SENDING: 'warning',
  DELIVERY_UNKNOWN: 'warning',
  FAILED: 'danger',
  CANCELLED: 'danger',
  VOIDED: 'danger',
  NEEDS_REFUND: 'danger',
  EXPIRED: 'neutral',
  TIMED_OUT: 'danger',
  SKIPPED_NO_CONSENT: 'neutral',
  MOCK_GENERATED: 'info',
}

export function StatusPill({ status, className }: { status: string; className?: string }) {
  const variant = STATUS_VARIANT_MAP[status] ?? 'neutral'
  return (
    <Badge variant={variant} className={className}>
      {status.replaceAll('_', ' ')}
    </Badge>
  )
}
