import type { HTMLAttributes, ReactNode } from 'react'
import { cn } from '../../lib/classNames'

export interface CardProps extends HTMLAttributes<HTMLDivElement> {
  children: ReactNode
  padding?: 'none' | 'sm' | 'md' | 'lg'
  variant?: 'default' | 'glass' | 'elevated'
}

const PADDING_CLASSES: Record<NonNullable<CardProps['padding']>, string> = {
  none: '',
  sm: 'p-3',
  md: 'p-5',
  lg: 'p-6',
}

const VARIANT_CLASSES: Record<NonNullable<CardProps['variant']>, string> = {
  default: 'border border-border bg-surface shadow-[var(--shadow-card)]',
  glass: 'cp-glass border border-white/10 shadow-[var(--shadow-elevated)]',
  elevated: 'border border-border-strong bg-surface shadow-[var(--shadow-elevated)]',
}

export function Card({
  children,
  padding = 'md',
  variant = 'default',
  className,
  ...rest
}: CardProps) {
  return (
    <div
      className={cn(
        'rounded-2xl transition-shadow duration-150',
        VARIANT_CLASSES[variant],
        PADDING_CLASSES[padding],
        className,
      )}
      {...rest}
    >
      {children}
    </div>
  )
}
