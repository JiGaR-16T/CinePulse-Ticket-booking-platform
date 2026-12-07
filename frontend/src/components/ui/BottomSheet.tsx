import { type ReactNode, useId, useRef } from 'react'
import { useDialogAccessibility } from './dialogUtils'

export interface BottomSheetProps {
  open: boolean
  onClose: () => void
  title: string
  children: ReactNode
  dismissible?: boolean
}

export function BottomSheet({
  open,
  onClose,
  title,
  children,
  dismissible = true,
}: BottomSheetProps) {
  const titleId = useId()
  const sheetRef = useRef<HTMLDivElement>(null)

  const handleClose = () => {
    if (dismissible) {
      onClose()
    }
  }

  useDialogAccessibility(open, handleClose, sheetRef)

  if (!open) return null

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-text-primary/60 md:items-center md:p-4"
      onMouseDown={(e) => {
        if (dismissible && e.target === e.currentTarget) {
          onClose()
        }
      }}
    >
      <div
        ref={sheetRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        className="safe-bottom w-full rounded-t-2xl border border-border bg-surface shadow-xl md:max-w-lg md:rounded-xl"
      >
        <div className="mx-auto mt-2 h-1 w-10 rounded-full bg-border-strong md:hidden" aria-hidden="true" />
        <div className="flex items-center justify-between border-b border-border px-5 py-3.5">
          <h2 id={titleId} className="text-base font-bold text-text-primary">
            {title}
          </h2>
          {dismissible && (
            <button
              type="button"
              onClick={onClose}
              aria-label="Close sheet"
              className="rounded-lg px-2 py-1 text-sm font-medium text-text-secondary hover:bg-surface-subtle hover:text-text-primary"
            >
              ×
            </button>
          )}
        </div>
        <div className="max-h-[75vh] overflow-y-auto px-5 py-4">{children}</div>
      </div>
    </div>
  )
}
