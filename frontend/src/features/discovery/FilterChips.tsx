import { Button } from '../../components/ui/Button'

export interface ActiveFilterChip {
  key: string
  label: string
  onRemove: () => void
}

export interface FilterChipsProps {
  chips: readonly ActiveFilterChip[]
  onResetAll: () => void
}

export function FilterChips({ chips, onResetAll }: FilterChipsProps) {
  if (chips.length === 0) return null

  return (
    <div className="flex flex-wrap items-center gap-2" aria-label="Active filters">
      {chips.map((chip) => (
        <button
          key={chip.key}
          type="button"
          onClick={chip.onRemove}
          aria-label={`Remove filter ${chip.label}`}
          className="inline-flex items-center gap-1.5 rounded-full border border-crimson/35 bg-crimson-soft px-3 py-1 text-xs font-semibold text-crimson hover:bg-crimson hover:text-text-inverse"
        >
          <span>{chip.label}</span>
          <span aria-hidden="true">×</span>
        </button>
      ))}
      <Button variant="ghost" size="sm" onClick={onResetAll}>
        Reset All
      </Button>
    </div>
  )
}
