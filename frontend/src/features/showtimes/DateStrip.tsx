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
  return (
    <div
      role="group"
      aria-label="Select show date"
      className={cn(
        'flex gap-2 overflow-x-auto pb-1',
        className,
      )}
    >
      {dates.map((item) => {
        const isSelected = item.dateIso === selectedDate
        return (
          <button
            key={item.dateIso}
            type="button"
            aria-pressed={isSelected}
            onClick={() => onSelectDate(item.dateIso)}
            className={cn(
              'flex min-w-18 shrink-0 flex-col items-center rounded-xl border px-3 py-2 text-center transition-colors',
              isSelected
                ? 'border-crimson bg-crimson text-text-inverse'
                : 'border-border bg-surface text-text-primary hover:border-crimson/50 hover:bg-crimson-soft',
            )}
          >
            <span
              className={cn(
                'text-[10px] font-semibold tracking-wide',
                isSelected ? 'text-text-inverse/90' : 'text-text-muted',
              )}
            >
              {item.relativeLabel ?? item.dayShort}
            </span>
            <span className="text-base font-bold leading-tight">{item.dayNum}</span>
            <span
              className={cn(
                'text-[10px] font-semibold',
                isSelected ? 'text-text-inverse/90' : 'text-text-secondary',
              )}
            >
              {item.monthShort}
            </span>
          </button>
        )
      })}
    </div>
  )
}
