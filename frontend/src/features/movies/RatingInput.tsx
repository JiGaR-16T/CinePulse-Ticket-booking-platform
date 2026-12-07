import { cn } from '../../lib/classNames'

export interface RatingInputProps {
  value: number
  onChange: (rating: number) => void
  disabled?: boolean
}

const SCORES = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10] as const

export function RatingInput({ value, onChange, disabled = false }: RatingInputProps) {
  return (
    <div role="radiogroup" aria-label="Rating out of 10" className="flex flex-wrap gap-1.5">
      {SCORES.map((score) => {
        const selected = value === score
        return (
          <button
            key={score}
            type="button"
            role="radio"
            aria-checked={selected}
            aria-label={`${score} out of 10`}
            disabled={disabled}
            onClick={() => onChange(score)}
            className={cn(
              'h-9 w-9 rounded-lg border text-sm font-bold transition-colors',
              selected
                ? 'border-crimson bg-crimson text-text-inverse'
                : 'border-border-strong bg-surface text-text-primary hover:border-crimson/50',
              disabled && 'cursor-not-allowed opacity-60',
            )}
          >
            {score}
          </button>
        )
      })}
    </div>
  )
}
