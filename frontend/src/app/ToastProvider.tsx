import { type ReactNode, useCallback, useMemo, useRef, useState } from 'react'
import { ToastContext, type ToastInput, type ToastItem, type ToastVariant } from './toast-context'
import { cn } from '../lib/classNames'

const VARIANT_CLASSES: Record<ToastVariant, string> = {
  info: 'border-border bg-surface text-text-primary',
  success: 'border-seat-available bg-success-bg text-text-primary',
  warning: 'border-seat-filling-fast bg-warning-bg text-text-primary',
  danger: 'border-danger bg-danger-bg text-text-primary',
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([])
  const counterRef = useRef(0)

  const dismissToast = useCallback((id: string) => {
    setToasts((prev) => prev.filter((item) => item.id !== id))
  }, [])

  const showToast = useCallback(
    (input: ToastInput): string => {
      counterRef.current += 1
      const id = `toast-${counterRef.current}`
      const durationMs = input.durationMs ?? 5000
      const item: ToastItem = {
        ...input,
        id,
        variant: input.variant ?? 'info',
      }
      setToasts((prev) => [...prev, item])
      if (durationMs > 0) {
        window.setTimeout(() => {
          dismissToast(id)
        }, durationMs)
      }
      return id
    },
    [dismissToast],
  )

  const value = useMemo(
    () => ({ toasts, showToast, dismissToast }),
    [toasts, showToast, dismissToast],
  )

  return (
    <ToastContext.Provider value={value}>
      {children}
      <div
        aria-live="polite"
        className="pointer-events-none fixed right-4 bottom-20 z-50 flex w-full max-w-sm flex-col gap-2 md:bottom-4"
      >
        {toasts.map((toast) => (
          <div
            key={toast.id}
            role={toast.variant === 'danger' ? 'alert' : 'status'}
            className={cn(
              'pointer-events-auto flex items-start justify-between gap-3 rounded-xl border px-4 py-3 shadow-[var(--shadow-floating)] transition-all duration-150',
              VARIANT_CLASSES[toast.variant],
            )}
          >
            <div className="min-w-0 flex-1 text-sm">
              <p className="font-semibold">{toast.title}</p>
              {toast.description && (
                <p className="mt-0.5 text-xs text-text-secondary">{toast.description}</p>
              )}
              {toast.requestId && (
                <p className="mt-1 font-mono text-[11px] text-text-muted">
                  Request ID: {toast.requestId}
                </p>
              )}
            </div>
            <button
              type="button"
              onClick={() => dismissToast(toast.id)}
              aria-label="Dismiss notification"
              className="rounded px-1.5 py-0.5 text-xs font-medium text-text-secondary hover:bg-canvas hover:text-text-primary"
            >
              ×
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}
