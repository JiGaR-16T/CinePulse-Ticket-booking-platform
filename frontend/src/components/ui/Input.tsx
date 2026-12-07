import type { InputHTMLAttributes } from 'react'
import { cn } from '../../lib/classNames'

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  invalid?: boolean
}

export function Input({ className, invalid, ...rest }: InputProps) {
  return (
    <input
      aria-invalid={invalid ? true : rest['aria-invalid']}
      className={cn(
        'block w-full rounded-xl border border-border-strong bg-surface px-3.5 py-2.5 text-sm text-text-primary transition-colors duration-150 placeholder:text-text-muted',
        'hover:border-text-muted focus:border-crimson focus:outline-none aria-[invalid=true]:border-danger disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:opacity-70',
        className,
      )}
      {...rest}
    />
  )
}
