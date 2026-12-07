import { Badge } from '../../components/ui/Badge'
import { cn } from '../../lib/classNames'

export interface ChipListProps {
  items: readonly string[]
  limit?: number
  variant?: 'neutral' | 'crimson'
  className?: string
}

export function ChipList({
  items,
  limit,
  variant = 'neutral',
  className,
}: ChipListProps) {
  if (!items || items.length === 0) return null
  const visible = limit ? items.slice(0, limit) : items
  const remaining = limit && items.length > limit ? items.length - limit : 0

  return (
    <div className={cn('flex flex-wrap gap-1.5', className)}>
      {visible.map((item) => (
        <Badge key={item} variant={variant}>
          {item}
        </Badge>
      ))}
      {remaining > 0 && <Badge variant="neutral">+{remaining}</Badge>}
    </div>
  )
}
