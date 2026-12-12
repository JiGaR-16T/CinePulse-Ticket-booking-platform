import type { ButtonHTMLAttributes, MouseEvent } from 'react'
import { cn } from '../../lib/classNames'

export type ButtonVariant = 'primary' | 'gold' | 'secondary' | 'ghost' | 'danger'
export type ButtonSize = 'sm' | 'md' | 'lg'

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant
  size?: ButtonSize
  loading?: boolean
}

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary: 'bg-crimson text-text-inverse hover:bg-crimson-hover border-transparent',
  gold: 'bg-[var(--color-gold)] text-[var(--color-gold-text,#0A0B10)] hover:bg-[var(--color-gold-hover,#E0B214)] border-transparent shadow-sm',
  secondary: 'bg-surface text-text-primary border-border-strong hover:bg-surface-subtle',
  ghost: 'bg-transparent text-text-primary border-transparent hover:bg-surface-subtle',
  danger: 'bg-danger text-text-inverse hover:bg-danger-hover border-transparent',
}

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: 'h-8 px-3 text-xs',
  md: 'h-10 px-4 text-sm',
  lg: 'h-11 px-5 text-base',
}

export function Button({
  variant = 'primary',
  size = 'md',
  loading = false,
  disabled = false,
  type = 'button',
  className,
  children,
  onClick,
  ...rest
}: ButtonProps) {
  const isBlocked = disabled || loading

  const handleClick = (event: MouseEvent<HTMLButtonElement>) => {
    if (isBlocked) {
      event.preventDefault()
      event.stopPropagation()
      return
    }
    onClick?.(event)
  }

  return (
    <button
      type={type}
      disabled={isBlocked}
      aria-busy={loading || undefined}
      onClick={handleClick}
      className={cn(
        'inline-flex items-center justify-center gap-2 rounded-xl border font-semibold transition-all duration-150',
        'active:scale-[0.98] disabled:cursor-not-allowed disabled:opacity-60 disabled:active:scale-100',
        VARIANT_CLASSES[variant],
        SIZE_CLASSES[size],
        className,
      )}
      {...rest}
    >
      {loading && (
        <span
          aria-hidden="true"
          className="h-4 w-4 animate-spin rounded-full border-2 border-current border-t-transparent"
        />
      )}
      {children}
    </button>
  )
}
