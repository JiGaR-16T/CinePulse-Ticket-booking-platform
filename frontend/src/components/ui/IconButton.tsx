import type { ButtonHTMLAttributes } from 'react'
import { cn } from '../../lib/classNames'

export interface IconButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  'aria-label': string
  variant?: 'default' | 'dark' | 'ghost'
}

const VARIANT_CLASSES: Record<NonNullable<IconButtonProps['variant']>, string> = {
  default: 'bg-surface text-text-primary border border-border hover:bg-surface-subtle',
  dark: 'bg-slate-hover text-text-inverse border border-transparent hover:opacity-90',
  ghost: 'bg-transparent text-current border border-transparent hover:bg-surface-subtle/20',
}

export function IconButton({
  variant = 'default',
  type = 'button',
  className,
  children,
  ...rest
}: IconButtonProps) {
  return (
    <button
      type={type}
      className={cn(
        'inline-flex h-9 w-9 items-center justify-center rounded-lg transition-colors disabled:cursor-not-allowed disabled:opacity-50',
        VARIANT_CLASSES[variant],
        className,
      )}
      {...rest}
    >
      {children}
    </button>
  )
}
