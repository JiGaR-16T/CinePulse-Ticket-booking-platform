import { cn } from '../../lib/classNames'

export interface JsonSafeTextProps {
  value: unknown
  fallback?: string
  preformatted?: boolean
  className?: string
}

/**
 * Renders untrusted API text or structured objects strictly as safe React text nodes
 * (never via dangerouslySetInnerHTML).
 */
export function JsonSafeText({
  value,
  fallback = '—',
  preformatted = false,
  className,
}: JsonSafeTextProps) {
  if (value === null || value === undefined) {
    return <span className={cn('text-text-muted', className)}>{fallback}</span>
  }

  if (typeof value === 'string') {
    const trimmed = value.trim()
    if (!trimmed) {
      return <span className={cn('text-text-muted', className)}>{fallback}</span>
    }
    return preformatted ? (
      <pre className={cn('whitespace-pre-wrap break-words font-mono text-xs', className)}>
        {value}
      </pre>
    ) : (
      <span className={className}>{value}</span>
    )
  }

  if (typeof value === 'number' || typeof value === 'boolean') {
    return <span className={className}>{String(value)}</span>
  }

  const serialized = JSON.stringify(value, null, 2)
  if (!serialized || serialized === '{}' || serialized === '[]') {
    return <span className={cn('text-text-muted', className)}>{fallback}</span>
  }
  return preformatted ? (
    <pre className={cn('overflow-x-auto whitespace-pre-wrap break-words font-mono text-xs', className)}>
      {serialized}
    </pre>
  ) : (
    <span className={cn('break-words font-mono text-xs', className)}>{serialized}</span>
  )
}
