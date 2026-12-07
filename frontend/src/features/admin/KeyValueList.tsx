import type { ReactNode } from 'react'
import { cn } from '../../lib/classNames'

export interface KeyValueItem {
  label: string
  value: ReactNode
}

export interface KeyValueListProps {
  items: KeyValueItem[]
  columns?: 1 | 2
  className?: string
}

export function KeyValueList({ items, columns = 2, className }: KeyValueListProps) {
  return (
    <dl
      className={cn(
        'grid gap-3',
        columns === 2 ? 'grid-cols-1 sm:grid-cols-2' : 'grid-cols-1',
        className,
      )}
    >
      {items.map((item) => (
        <div key={item.label} className="rounded-lg border border-border bg-canvas/50 px-3 py-2">
          <dt className="text-[11px] font-semibold uppercase tracking-wide text-text-muted">
            {item.label}
          </dt>
          <dd className="mt-1 text-sm font-medium text-text-primary">{item.value}</dd>
        </div>
      ))}
    </dl>
  )
}
