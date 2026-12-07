import { type ReactNode, useId, useRef } from 'react'
import { cn } from '../../lib/classNames'
import { useDialogAccessibility } from './dialogUtils'

export interface DrawerProps {
  open: boolean
  onClose: () => void
  title: string
  side?: 'left' | 'right'
  children: ReactNode
}

export function Drawer({
  open,
  onClose,
  title,
  side = 'left',
  children,
}: DrawerProps) {
  const titleId = useId()
  const drawerRef = useRef<HTMLDivElement>(null)

  useDialogAccessibility(open, onClose, drawerRef)

  if (!open) return null

  return (
    <div
      className={cn(
        'fixed inset-0 z-50 flex bg-text-primary/60',
        side === 'right' ? 'justify-end' : 'justify-start',
      )}
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) {
          onClose()
        }
      }}
    >
      <div
        ref={drawerRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        className="safe-top safe-bottom flex h-full w-72 max-w-[85vw] flex-col border-border bg-surface shadow-2xl"
      >
        <div className="flex items-center justify-between border-b border-border px-4 py-3.5">
          <h2 id={titleId} className="text-base font-bold text-text-primary">
            {title}
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close drawer"
            className="rounded-lg px-2 py-1 text-sm font-medium text-text-secondary hover:bg-surface-subtle hover:text-text-primary"
          >
            ×
          </button>
        </div>
        <div className="flex-1 overflow-y-auto p-4">{children}</div>
      </div>
    </div>
  )
}
