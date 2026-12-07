import { Badge, StatusPill, type BadgeVariant } from '../../components/ui/Badge'

export interface StatusBadgeProps {
  status?: string
  active?: boolean
  activeLabel?: string
  inactiveLabel?: string
  variant?: BadgeVariant
  label?: string
  className?: string
}

export function StatusBadge({
  status,
  active,
  activeLabel = 'Active',
  inactiveLabel = 'Inactive',
  variant,
  label,
  className,
}: StatusBadgeProps) {
  if (label !== undefined) {
    return (
      <Badge variant={variant ?? 'neutral'} className={className}>
        {label}
      </Badge>
    )
  }

  if (active !== undefined) {
    return (
      <Badge variant={active ? 'success' : 'neutral'} className={className}>
        {active ? activeLabel : inactiveLabel}
      </Badge>
    )
  }

  return <StatusPill status={status ?? 'UNKNOWN'} className={className} />
}
