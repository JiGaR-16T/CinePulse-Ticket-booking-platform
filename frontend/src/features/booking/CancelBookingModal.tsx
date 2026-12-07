import { useState } from 'react'
import { cancelBooking } from '../../api'
import { useToast } from '../../app/toast-context'
import { BottomSheet } from '../../components/ui/BottomSheet'
import { Button } from '../../components/ui/Button'
import { FormField } from '../../components/ui/FormField'
import { Modal } from '../../components/ui/Modal'
import { Select } from '../../components/ui/Select'
import { useMediaQuery } from '../../hooks/useMediaQuery'
import { formatShowDateAndTime } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type { CancelBookingResponse } from '../../types'

export interface CancelBookingTarget {
  bookingId: number
  bookingReference: string
  movieTitle: string
  theaterName: string
  localDate: string
  localTime?: string | null
  startAtUtc: string
  timezone: string
  seatNumbers: string[]
  totalPrice: number
}

export interface CancelBookingModalProps {
  open: boolean
  booking: CancelBookingTarget | null
  onClose: () => void
  onCancelled: (response: CancelBookingResponse) => void
}

const CANCEL_REASONS = [
  'Plan changed',
  'Booked wrong showtime',
  'Other',
] as const

export function CancelBookingModal({
  open,
  booking,
  onClose,
  onCancelled,
}: CancelBookingModalProps) {
  const isDesktop = useMediaQuery('(min-width: 768px)')
  const { showToast } = useToast()

  const [reasonChoice, setReasonChoice] = useState<string>(CANCEL_REASONS[0])
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  if (!open || !booking) return null

  const { date, time } = formatShowDateAndTime({
    localDate: booking.localDate,
    localTime: booking.localTime,
    startAtUtc: booking.startAtUtc,
    timezone: booking.timezone,
  })

  const handleConfirm = async () => {
    setErrorMsg(null)
    setSubmitting(true)
    try {
      const res = await cancelBooking(booking.bookingId, {
        reason: reasonChoice,
      })
      showToast({
        title:
          res.refundStatus === 'NOT_APPLICABLE_ZERO_AMOUNT'
            ? 'Booking cancelled — seats released'
            : 'Seats Released & Simulated Refund Processed',
        description: res.refundRef
          ? `Refund Ref: ${res.refundRef} (${formatInr(res.refundAmount)})`
          : 'No refund required for zero-amount booking.',
        variant: 'success',
      })
      onCancelled(res)
      onClose()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setErrorMsg(apiErr.detail)
    } finally {
      setSubmitting(false)
    }
  }

  const content = (
    <div className="space-y-4">
      <div className="rounded-xl border border-border bg-surface-subtle p-3.5 text-sm">
        <p className="font-bold text-text-primary">{booking.movieTitle}</p>
        <p className="text-xs text-text-secondary">
          {booking.theaterName} · {date} {time}
        </p>
        <p className="mt-1 text-xs font-medium text-text-primary">
          Booking Ref: <span className="font-mono">{booking.bookingReference}</span> · Seats:{' '}
          {booking.seatNumbers.join(', ')}
        </p>
      </div>

      <div className="rounded-xl border border-seat-filling-fast/35 bg-warning-bg p-3 text-xs text-warning">
        <p className="font-bold">Cancellation Policy</p>
        <p className="mt-0.5">
          Self-service cancellation voids your ticket and releases seats immediately. Eligible
          only for active tickets inside the venue&apos;s pre-showtime cutoff window.
        </p>
      </div>

      <div className="flex items-center justify-between rounded-xl border border-border bg-surface px-4 py-3">
        <span className="text-xs font-semibold text-text-secondary">
          Estimated Simulated Refund
        </span>
        <span className="text-base font-extrabold text-text-primary tabular-nums">
          {booking.totalPrice > 0
            ? `${formatInr(booking.totalPrice)} (MOCK)`
            : `${formatInr(0)} (Zero-amount booking)`}
        </span>
      </div>

      <FormField label="Reason for cancellation (optional)" htmlFor="cancel-reason-select">
        <Select
          id="cancel-reason-select"
          value={reasonChoice}
          disabled={submitting}
          onChange={(e) => setReasonChoice(e.target.value)}
        >
          {CANCEL_REASONS.map((r) => (
            <option key={r} value={r}>
              {r}
            </option>
          ))}
        </Select>
      </FormField>

      {errorMsg && (
        <p role="alert" className="rounded-lg bg-danger-bg px-3 py-2 text-xs font-medium text-danger">
          {errorMsg}
        </p>
      )}

      <div className="flex flex-wrap justify-end gap-2 border-t border-border pt-3">
        <Button variant="secondary" disabled={submitting} onClick={onClose}>
          Keep Tickets
        </Button>
        <Button variant="danger" loading={submitting} onClick={() => void handleConfirm()}>
          {submitting ? 'Cancelling booking...' : 'Confirm Cancellation'}
        </Button>
      </div>
    </div>
  )

  if (isDesktop) {
    return (
      <Modal
        open={open}
        onClose={onClose}
        dismissible={!submitting}
        closeOnBackdropClick={!submitting}
        title="Cancel Booking"
      >
        {content}
      </Modal>
    )
  }

  return (
    <BottomSheet
      open={open}
      onClose={onClose}
      dismissible={!submitting}
      title="Cancel Booking"
    >
      {content}
    </BottomSheet>
  )
}
