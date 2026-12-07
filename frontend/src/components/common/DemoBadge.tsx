import { Badge } from '../ui/Badge'

export interface DemoBadgeProps {
  kind?: 'demo' | 'coming-soon'
  className?: string
}

export function DemoBadge({ kind = 'demo', className }: DemoBadgeProps) {
  if (kind === 'coming-soon') {
    return (
      <Badge variant="info" className={className}>
        Coming soon
      </Badge>
    )
  }
  return (
    <Badge variant="warning" className={className}>
      Demo data
    </Badge>
  )
}
