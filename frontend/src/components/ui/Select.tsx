import type { SelectHTMLAttributes } from 'react'
import { cn } from '../../lib/classNames'

export type SelectProps = SelectHTMLAttributes<HTMLSelectElement>

export function Select({ className, children, ...rest }: SelectProps) {
  return (
    <select
      className={cn(
        'block w-full rounded-lg border border-border-strong bg-surface px-3 py-2 text-sm text-text-primary',
        'aria-[invalid=true]:border-danger disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:opacity-70',
        className,
      )}
      {...rest}
    >
      {children}
    </select>
  )
}
