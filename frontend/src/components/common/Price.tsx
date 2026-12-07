import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'

export interface PriceProps {
  amount: number | string | null | undefined
  className?: string
}

export function Price({ amount, className }: PriceProps) {
  return (
    <span className={cn('tabular-nums font-semibold', className)}>
      {formatInr(amount)}
    </span>
  )
}
