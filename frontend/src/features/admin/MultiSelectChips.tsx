import { cn } from '../../lib/classNames'

export interface MultiSelectOption {
  id: number
  label: string
  sublabel?: string
}

export interface MultiSelectChipsProps {
  legend: string
  options: MultiSelectOption[]
  selectedIds: number[]
  onChange: (nextIds: number[]) => void
  error?: string
  hint?: string
  emptyText?: string
  required?: boolean
}

export function MultiSelectChips({
  legend,
  options,
  selectedIds,
  onChange,
  error,
  hint,
  emptyText = 'No options available.',
  required = false,
}: MultiSelectChipsProps) {
  const toggleOption = (id: number) => {
    if (selectedIds.includes(id)) {
      onChange(selectedIds.filter((item) => item !== id))
    } else {
      onChange([...selectedIds, id])
    }
  }

  return (
    <fieldset className="space-y-2 rounded-lg border border-border p-3">
      <div className="flex items-center justify-between gap-2">
        <legend className="px-1 text-xs font-semibold text-text-primary">
          {legend}
          {required && <span className="ml-0.5 text-crimson">*</span>}
        </legend>
        <div className="flex items-center gap-2 text-xs text-text-muted">
          <span>{selectedIds.length} selected</span>
          {selectedIds.length > 0 && (
            <button
              type="button"
              onClick={() => onChange([])}
              className="font-medium text-crimson hover:underline"
            >
              Clear
            </button>
          )}
        </div>
      </div>

      {options.length === 0 ? (
        <p className="text-xs text-text-muted">{emptyText}</p>
      ) : (
        <div className="flex flex-wrap gap-2">
          {options.map((opt) => {
            const active = selectedIds.includes(opt.id)
            return (
              <button
                key={opt.id}
                type="button"
                aria-pressed={active}
                onClick={() => toggleOption(opt.id)}
                className={cn(
                  'rounded-full border px-3 py-1 text-xs font-medium transition-colors',
                  active
                    ? 'border-crimson bg-crimson text-text-inverse'
                    : 'border-border-strong bg-surface text-text-primary hover:bg-surface-subtle',
                )}
              >
                {opt.label}
                {opt.sublabel ? ` (${opt.sublabel})` : ''}
              </button>
            )
          })}
        </div>
      )}

      {error ? (
        <p role="alert" className="text-xs font-medium text-danger">
          {error}
        </p>
      ) : hint ? (
        <p className="text-xs text-text-muted">{hint}</p>
      ) : null}
    </fieldset>
  )
}
