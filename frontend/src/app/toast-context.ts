import { createContext, useContext } from 'react'

export type ToastVariant = 'info' | 'success' | 'warning' | 'danger'

export interface ToastInput {
  title: string
  description?: string
  variant?: ToastVariant
  requestId?: string
  durationMs?: number
}

export interface ToastItem extends ToastInput {
  id: string
  variant: ToastVariant
}

export interface ToastContextValue {
  toasts: ToastItem[]
  showToast: (toast: ToastInput) => string
  dismissToast: (id: string) => void
}

export const ToastContext = createContext<ToastContextValue | null>(null)

export function useToast(): ToastContextValue {
  const ctx = useContext(ToastContext)
  if (!ctx) {
    throw new Error('useToast must be used within a ToastProvider')
  }
  return ctx
}
