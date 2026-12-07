import type { ApiError } from '../../types'
import { cn } from '../../lib/classNames'
import { AppIcon } from '../ui/AppIcon'
import { Button } from '../ui/Button'

export interface ErrorStateProps {
  title?: string
  message?: string
  error?: ApiError | null
  onRetry?: () => void
  retryLabel?: string
  className?: string
}

export function ErrorState({
  title,
  message,
  error,
  onRetry,
  retryLabel = 'Try Again',
  className,
}: ErrorStateProps) {
  const resolvedTitle = title ?? error?.title ?? 'Unable to load content'
  const resolvedMessage =
    message ?? error?.detail ?? 'Something went wrong while fetching data. Please retry.'

  return (
    <div
      role="alert"
      className={cn(
        'flex flex-col items-center justify-center rounded-2xl border border-danger/30 bg-danger-bg px-6 py-8 text-center',
        className,
      )}
    >
      <div
        aria-hidden="true"
        className="mb-3 flex h-11 w-11 items-center justify-center rounded-full bg-danger/10 text-danger"
      >
        <AppIcon name="alertCircle" size={22} />
      </div>
      <h3 className="text-base font-bold text-danger">{resolvedTitle}</h3>
      <p className="mt-1 max-w-md text-sm text-text-primary">{resolvedMessage}</p>
      {error?.requestId && (
        <p className="mt-2 font-mono text-xs text-text-secondary">
          Request ID: {error.requestId}
        </p>
      )}
      {onRetry && (
        <div className="mt-4">
          <Button variant="secondary" size="sm" onClick={onRetry}>
            {retryLabel}
          </Button>
        </div>
      )}
    </div>
  )
}
