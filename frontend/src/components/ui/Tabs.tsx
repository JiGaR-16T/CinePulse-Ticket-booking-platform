import { type KeyboardEvent, type ReactNode, useId } from 'react'
import { cn } from '../../lib/classNames'

export interface TabItem {
  id: string
  label: string
  content: ReactNode
  badge?: string | number
}

export interface TabsProps {
  items: TabItem[]
  activeId: string
  onChange: (id: string) => void
  ariaLabel?: string
  className?: string
}

export function Tabs({
  items,
  activeId,
  onChange,
  ariaLabel = 'Tabs',
  className,
}: TabsProps) {
  const baseId = useId()
  const activeItem = items.find((t) => t.id === activeId) ?? items[0]

  const handleKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    if (items.length === 0) return
    let nextIndex = -1
    if (event.key === 'ArrowRight') {
      nextIndex = (index + 1) % items.length
    } else if (event.key === 'ArrowLeft') {
      nextIndex = (index - 1 + items.length) % items.length
    } else if (event.key === 'Home') {
      nextIndex = 0
    } else if (event.key === 'End') {
      nextIndex = items.length - 1
    }
    if (nextIndex !== -1) {
      event.preventDefault()
      const next = items[nextIndex]
      onChange(next.id)
      const nextEl = document.getElementById(`${baseId}-tab-${next.id}`)
      nextEl?.focus()
    }
  }

  return (
    <div className={className}>
      <div
        role="tablist"
        aria-label={ariaLabel}
        className="flex gap-1 overflow-x-auto border-b border-border"
      >
        {items.map((item, idx) => {
          const isSelected = activeItem?.id === item.id
          return (
            <button
              key={item.id}
              id={`${baseId}-tab-${item.id}`}
              type="button"
              role="tab"
              aria-selected={isSelected}
              aria-controls={`${baseId}-panel-${item.id}`}
              tabIndex={isSelected ? 0 : -1}
              onClick={() => onChange(item.id)}
              onKeyDown={(e) => handleKeyDown(e, idx)}
              className={cn(
                'inline-flex shrink-0 items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors',
                isSelected
                  ? 'border-crimson text-crimson'
                  : 'border-transparent text-text-secondary hover:text-text-primary',
              )}
            >
              <span>{item.label}</span>
              {item.badge !== undefined && (
                <span className="rounded-full bg-surface-subtle px-2 py-0.5 text-xs font-semibold text-text-secondary">
                  {item.badge}
                </span>
              )}
            </button>
          )
        })}
      </div>

      {activeItem && (
        <div
          id={`${baseId}-panel-${activeItem.id}`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-${activeItem.id}`}
          className="pt-4"
        >
          {activeItem.content}
        </div>
      )}
    </div>
  )
}
