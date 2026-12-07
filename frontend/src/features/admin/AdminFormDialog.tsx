import { type FormEvent, type ReactNode, useId } from 'react'
import { Button } from '../../components/ui/Button'
import { Modal, type ModalProps } from '../../components/ui/Modal'
import type { ApiError } from '../../types'

export interface AdminFormDialogProps {
  open: boolean
  onClose: () => void
  onSubmit: (event: FormEvent<HTMLFormElement>) => void | Promise<void>
  title: string
  submitLabel?: string
  cancelLabel?: string
  submitting?: boolean
  error?: string | ApiError | null
  size?: ModalProps['size']
  panelClassName?: string
  children: ReactNode
}

export function AdminFormDialog({
  open,
  onClose,
  onSubmit,
  title,
  submitLabel = 'Save',
  cancelLabel = 'Cancel',
  submitting = false,
  error = null,
  size = 'md',
  panelClassName,
  children,
}: AdminFormDialogProps) {
  const formId = useId()

  const errorMessage =
    typeof error === 'string' ? error : error ? error.detail : null
  const requestId = typeof error === 'object' && error ? error.requestId : undefined

  const handleClose = () => {
    if (!submitting) {
      onClose()
    }
  }

  return (
    <Modal
      open={open}
      onClose={handleClose}
      title={title}
      size={size}
      panelClassName={panelClassName}
      dismissible={!submitting}
      closeOnBackdropClick={!submitting}
      footer={
        <>
          <Button variant="secondary" onClick={handleClose} disabled={submitting}>
            {cancelLabel}
          </Button>
          <Button type="submit" form={formId} variant="primary" loading={submitting}>
            {submitLabel}
          </Button>
        </>
      }
    >
      <form
        id={formId}
        noValidate
        onSubmit={(e) => {
          e.preventDefault()
          if (!submitting) {
            void onSubmit(e)
          }
        }}
        className="space-y-4"
      >
        {errorMessage && (
          <div
            role="alert"
            className="rounded-lg border border-danger/30 bg-danger-bg px-3 py-2 text-xs text-danger"
          >
            <p className="font-semibold">{errorMessage}</p>
            {requestId && (
              <p className="mt-0.5 font-mono text-[11px] opacity-80">
                Request ID: {requestId}
              </p>
            )}
          </div>
        )}
        {children}
      </form>
    </Modal>
  )
}
