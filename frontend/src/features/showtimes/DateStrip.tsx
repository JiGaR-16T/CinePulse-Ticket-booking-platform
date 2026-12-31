import { useEffect, useRef } from 'react'
import { cn } from '../../lib/classNames'
import type { DateStripOption } from '../../lib/date'

export interface DateStripProps {
  dates: readonly DateStripOption[]
  selectedDate: string
  onSelectDate: (dateIso: string) => void
  className?: string
}

export function DateStrip({
  dates,
  selectedDate,
  onSelectDate,
  className,
}: DateStripProps) {
  const scrollerRef = useRef<HTMLDivElement | null>(null)
  const itemRefs = useRef<Record<string, HTMLButtonElement | null>>({})

  useEffect(() => {
    const activeEl = itemRefs.current[selectedDate]
    if (activeEl && typeof activeEl.scrollIntoView === 'function') {
      activeEl.scrollIntoView({ behavior: 'smooth', inline: 'center', block: 'nearest' })
    }
  }, [selectedDate])

  const scrollByStrip = (direction: -1 | 1) => {
    const el = scrollerRef.current
    if (!el || typeof el.scrollBy !== 'function') return
    el.scrollBy({ left: direction * 260, behavior: 'smooth' })
  }

  const handleKeyDown = (e: React.KeyboardEvent<HTMLButtonElement>, index: number) => {
    if (e.key === 'ArrowRight' && index < dates.length - 1) {
      e.preventDefault()
      const next = dates[index + 1]
      onSelectDate(next.dateIso)
      itemRefs.current[next.dateIso]?.focus()
    } else if (e.key === 'ArrowLeft' && index > 0) {
      e.preventDefault()
      const prev = dates[index - 1]
      onSelectDate(prev.dateIso)
      itemRefs.current[prev.dateIso]?.focus()
    }
  }

  return (
    <div className={cn('relative flex items-center gap-1.5', className)}>
      <button
        type="button"
        aria-label="Scroll dates left"
        onClick={() => scrollByStrip(-1)}
        className="hidden h-10 w-8 shrink-0 items-center justify-center rounded-lg border border-border bg-surface text-sm font-bold text-text-secondary hover:bg-surface-subtle sm:inline-flex"
      >
        ‹
      </button>

      <div
        ref={scrollerRef}
        role="group"
        aria-label="Select show date"
        className="no-scrollbar flex flex-1 snap-x snap-mandatory gap-2 overflow-x-auto pb-1"
      >
        {dates.map((item, idx) => {
          const isSelected = item.dateIso === selectedDate
          const prevMonth = idx > 0 ? dates[idx - 1].monthShort : item.monthShort
          const monthChanged = idx > 0 && item.monthShort !== prevMonth
          return (
            <button
              key={item.dateIso}
              ref={(el) => {
                itemRefs.current[item.dateIso] = el
              }}
              type="button"
              aria-pressed={isSelected}
              onClick={() => onSelectDate(item.dateIso)}
              onKeyDown={(e) => handleKeyDown(e, idx)}
              className={cn(
                'flex min-w-18 shrink-0 snap-start flex-col items-center rounded-xl border px-3 py-2 text-center transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-crimson',
                isSelected
                  ? 'border-crimson bg-crimson text-text-inverse shadow-sm'
                  : item.isWeekend
                    ? 'border-crimson/25 bg-crimson-soft/40 text-text-primary hover:border-crimson/60'
                    : 'border-border bg-surface text-text-primary hover:border-crimson/50 hover:bg-crimson-soft',
              )}
            >
              <span
                className={cn(
                  'text-[10px] font-semibold tracking-wide',
                  isSelected
                    ? 'text-text-inverse/90'
                    : item.relativeLabel === 'Today'
                      ? 'text-crimson'
                      : 'text-text-muted',
                )}
              >
                {item.relativeLabel ?? item.dayShort}
              </span>
              <span className="text-base font-bold leading-tight">{item.dayNum}</span>
              <span
                className={cn(
                  'text-[10px] font-semibold',
                  isSelected
                    ? 'text-text-inverse/90'
                    : monthChanged
                      ? 'text-crimson'
                      : 'text-text-secondary',
                )}
              >
                {item.monthShort}
              </span>
            </button>
          )
        })}
      </div>

      <button
        type="button"
        aria-label="Scroll dates right"
        onClick={() => scrollByStrip(1)}
        className="hidden h-10 w-8 shrink-0 items-center justify-center rounded-lg border border-border bg-surface text-sm font-bold text-text-secondary hover:bg-surface-subtle sm:inline-flex"
      >
        ›
      </button>
    </div>
  )
}
