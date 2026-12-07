import type { InputHTMLAttributes } from 'react'
import { cn } from '../../lib/classNames'

export interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label?: string
}

export function Checkbox({ label, className, id, ...rest }: CheckboxProps) {
  return (
    <label htmlFor={id} className={cn('inline-flex cursor-pointer items-center gap-2 text-sm text-text-primary', className)}>
      <input
        id={id}
        type="checkbox"
        className="h-4 w-4 rounded border-border-strong accent-crimson"
        {...rest}
      />
      {label && <span>{label}</span>}
    </label>
  )
}

export interface RadioProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label?: string
}

export function Radio({ label, className, id, ...rest }: RadioProps) {
  return (
    <label htmlFor={id} className={cn('inline-flex cursor-pointer items-center gap-2 text-sm text-text-primary', className)}>
      <input
        id={id}
        type="radio"
        className="h-4 w-4 border-border-strong accent-crimson"
        {...rest}
      />
      {label && <span>{label}</span>}
    </label>
  )
}

export interface ToggleProps {
  id?: string
  checked: boolean
  onChange: (checked: boolean) => void
  label?: string
  disabled?: boolean
}

export function Toggle({ id, checked, onChange, label, disabled = false }: ToggleProps) {
  return (
    <div className="inline-flex items-center gap-2.5">
      <button
        id={id}
        type="button"
        role="switch"
        aria-checked={checked}
        aria-label={label}
        disabled={disabled}
        onClick={() => !disabled && onChange(!checked)}
        className={cn(
          'relative inline-flex h-6 w-11 shrink-0 items-center rounded-full border-2 border-transparent transition-colors',
          checked ? 'bg-crimson' : 'bg-border-strong',
          disabled ? 'cursor-not-allowed opacity-60' : 'cursor-pointer',
        )}
      >
        <span
          aria-hidden="true"
          className={cn(
            'inline-block h-5 w-5 transform rounded-full bg-surface shadow transition-transform',
            checked ? 'translate-x-5' : 'translate-x-0',
          )}
        />
      </button>
      {label && (
        <span className="text-sm text-text-primary">{label}</span>
      )}
    </div>
  )
}
