import { useCallback, useEffect, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { getBookingDetail, simulatePayment } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { Spinner } from '../../components/ui/Spinner'
import { HoldCountdownBanner } from '../../features/booking/HoldCountdownBanner'
import { HoldExpiredModal } from '../../features/booking/HoldExpiredModal'
import { PriceBreakdownCard } from '../../features/booking/PriceBreakdownCard'
import { useAsync } from '../../hooks/useAsync'
import { useServerCountdown } from '../../hooks/useServerCountdown'
import {
  type CheckoutIntentDraft,
  clearCheckoutDraft,
  getCheckoutDraft,
} from '../../lib/checkoutDraftStore'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { clearGuestSeatSelection } from '../../lib/guestSeatSelection'
import {
  clearActionIdempotencyKey,
  getOrCreateActionIdempotencyKey,
} from '../../lib/idempotency'
import { formatInr } from '../../lib/money'
import { cn } from '../../lib/classNames'
import type {
  BookingDetailDto,
  PaymentMethod,
  SimulatePaymentResponse,
  SimulatedPaymentOutcome,
  TicketDeliveryMode,
} from '../../types'

const METHOD_OPTIONS: ReadonlyArray<{
  id: PaymentMethod
  tabLabel: string
  demoLabel: string
  description: string
}> = [
  {
    id: 'UPI',
    tabLabel: 'UPI',
    demoLabel: 'Demo UPI Wallet',
    description: 'Simulated instant UPI collect (no UPI ID or PIN accepted).',
  },
  {
    id: 'CARD',
    tabLabel: 'Credit / Debit Card',
    demoLabel: 'Demo Card Gateway',
    description: 'Simulated card authorization (zero card numbers, expiry, or CVV fields).',
  },
  {
    id: 'NET_BANKING',
    tabLabel: 'Net Banking',
    demoLabel: 'Demo Net Banking',
    description: 'Simulated bank transfer (no banking passwords collected).',
  },
  {
    id: 'WALLET',
    tabLabel: 'Mobile Wallet',
    demoLabel: 'Demo Mobile Wallet',
    description: 'Simulated wallet debit under MOCK sandbox mode.',
  },
]

const PROCESSING_DELAY_MS = 1200

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => {
    window.setTimeout(resolve, ms)
  })
}

export function PaymentPage() {
  const { bookingId } = useParams<{ bookingId: string }>()
  const parsedBookingId = Number.parseInt(bookingId ?? '', 10)
  const validBookingId = Number.isInteger(parsedBookingId) && parsedBookingId > 0

  const navigate = useNavigate()
  const location = useLocation()
  const { user } = useAuth()
  const { showToast } = useToast()

  const locationDraft = (location.state as CheckoutIntentDraft | null) ?? null
  const storeDraft = validBookingId ? getCheckoutDraft(parsedBookingId) : null
  const initialDraft = locationDraft ?? storeDraft

  const [selectedMethod, setSelectedMethod] = useState<PaymentMethod>(
    () => initialDraft?.paymentMethod ?? 'UPI',
  )
  const deliveryMode: TicketDeliveryMode =
    initialDraft?.deliveryMode ?? user?.ticketMode ?? 'M_TICKET'
  const couponCode = initialDraft?.couponCode ?? null

  const [processing, setProcessing] = useState(false)
  const [holdExpiredError, setHoldExpiredError] = useState(false)
  const [nonSuccessResult, setNonSuccessResult] = useState<SimulatePaymentResponse | null>(null)

  const loadBooking = useCallback(
    (signal: AbortSignal) => getBookingDetail(parsedBookingId, signal),
    [parsedBookingId],
  )

  const {
    data: booking,
    error: bookingError,
    loading,
    refetch,
  } = useAsync<BookingDetailDto>(loadBooking, [parsedBookingId], {
    enabled: validBookingId,
  })

  const { remainingSeconds, expired } = useServerCountdown(
    booking?.holdExpiresAt,
    booking?.serverTime,
  )

  useEffect(() => {
    if (bookingError?.status === 403) {
      showToast({
        title: 'Access denied',
        description: 'You do not have permission to pay for this booking.',
        variant: 'danger',
      })
      navigate('/bookings', { replace: true })
    }
  }, [bookingError, navigate, showToast])

  useEffect(() => {
    if (booking?.status === 'CONFIRMED' && !nonSuccessResult) {
      navigate(`/bookings/${booking.bookingId}/confirmation`, { replace: true })
    }
  }, [booking, nonSuccessResult, navigate])

  const isExpired =
    !nonSuccessResult &&
    (holdExpiredError ||
      booking?.status === 'EXPIRED' ||
      (booking?.status === 'HOLD' && expired))

  const handleSimulateOutcome = async (outcome: SimulatedPaymentOutcome) => {
    if (!booking || processing || isExpired || booking.status !== 'HOLD') return

    const activeCoupon = couponCode ?? booking.pricing.couponCode ?? null
    const intentId = `pay:${booking.bookingId}:${selectedMethod}:${activeCoupon ?? 'NONE'}:${deliveryMode}:${outcome}`
    const idempotencyKey = getOrCreateActionIdempotencyKey(intentId)

    setProcessing(true)
    try {
      const [result] = await Promise.all([
        simulatePayment(
          {
            bookingId: booking.bookingId,
            paymentMethod: selectedMethod,
            couponCode: activeCoupon,
            deliveryMode,
            simulateOutcome: outcome,
          },
          idempotencyKey,
        ),
        sleep(PROCESSING_DELAY_MS),
      ])

      clearActionIdempotencyKey(intentId)

      if (result.paymentStatus === 'SUCCESS' && result.bookingStatus === 'CONFIRMED') {
        clearCheckoutDraft(booking.bookingId)
        clearGuestSeatSelection()
        navigate(`/bookings/${booking.bookingId}/confirmation`, { replace: true })
        return
      }

      clearCheckoutDraft(booking.bookingId)
      setNonSuccessResult(result)
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.code === 'HOLD_EXPIRED' || apiErr.status === 409) {
        clearActionIdempotencyKey(intentId)
        if (apiErr.code === 'HOLD_EXPIRED') {
          setHoldExpiredError(true)
        } else {
          showToast({
            title: 'Payment conflict',
            description: apiErr.detail,
            variant: 'danger',
            requestId: apiErr.requestId,
          })
          refetch()
        }
      } else if (apiErr.status === 403) {
        navigate('/bookings', { replace: true })
      } else {
        showToast({
          title: 'Payment error',
          description: apiErr.detail,
          variant: 'danger',
          requestId: apiErr.requestId,
        })
      }
    } finally {
      setProcessing(false)
    }
  }

  if (!validBookingId || bookingError?.status === 404) {
    return (
      <Card className="mx-auto max-w-lg text-center">
        <h1 className="text-xl font-bold text-text-primary">Booking not found</h1>
        <div className="mt-4">
          <Link
            to="/bookings"
            className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Go to My Bookings
          </Link>
        </div>
      </Card>
    )
  }

  if (bookingError && bookingError.status !== 403) {
    return (
      <ErrorState
        title="Unable to load payment session"
        error={bookingError}
        onRetry={refetch}
      />
    )
  }

  if (loading && !booking) {
    return (
      <div className="mx-auto max-w-3xl space-y-4" aria-busy="true">
        <Skeleton className="h-16 rounded-xl" />
        <Skeleton className="h-80 rounded-2xl" />
      </div>
    )
  }

  if (!booking) return null

  // Non-success outcome status screen (FAILED / CANCELLED / TIMED_OUT)
  if (nonSuccessResult) {
    const reasonText =
      nonSuccessResult.paymentStatus === 'FAILED'
        ? 'The simulated gateway declined the payment. Held seats have been released back to the show.'
        : nonSuccessResult.paymentStatus === 'CANCELLED'
          ? 'You cancelled the simulated payment. Held seats have been released.'
          : 'The simulated payment timed out before completion. Held seats have been released.'

    return (
      <div className="mx-auto max-w-2xl space-y-5">
        <div
          role="status"
          className="rounded-xl border border-seat-filling-fast/40 bg-warning-bg px-4 py-3 text-sm font-semibold text-warning"
        >
          Demo Payment Sandbox — No Real Money Charged (Mode: MOCK)
        </div>

        <Card className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h1 className="text-2xl font-extrabold text-text-primary">
              Payment {nonSuccessResult.paymentStatus.replaceAll('_', ' ')}
            </h1>
            <Badge variant="danger">{nonSuccessResult.paymentStatus}</Badge>
          </div>

          <p className="text-sm text-text-secondary">{reasonText}</p>

          <dl className="grid gap-3 rounded-xl border border-border bg-surface-subtle p-4 text-xs sm:grid-cols-2">
            <div>
              <dt className="font-semibold text-text-secondary">Booking Reference</dt>
              <dd className="mt-0.5 font-bold text-text-primary">
                {nonSuccessResult.bookingReference}
              </dd>
            </div>
            <div>
              <dt className="font-semibold text-text-secondary">Transaction Reference</dt>
              <dd className="mt-0.5 font-mono font-bold text-text-primary">
                {nonSuccessResult.transactionRef}
              </dd>
            </div>
            <div>
              <dt className="font-semibold text-text-secondary">Payment Mode</dt>
              <dd className="mt-0.5 font-semibold text-text-primary">
                {nonSuccessResult.paymentMode} ({nonSuccessResult.providerCode})
              </dd>
            </div>
            <div>
              <dt className="font-semibold text-text-secondary">Paid Timestamp</dt>
              <dd className="mt-0.5 font-semibold text-text-primary">
                {nonSuccessResult.paidAt ?? 'Not charged (null)'}
              </dd>
            </div>
          </dl>

          <div className="flex flex-wrap gap-3 pt-2">
            <Button onClick={() => navigate(`/shows/${booking.show.showId}/seats`)}>
              Select Seats Again
            </Button>
            <Link
              to="/movies"
              className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
            >
              Browse Movies
            </Link>
          </div>
        </Card>
      </div>
    )
  }

  const activeMethod =
    METHOD_OPTIONS.find((m) => m.id === selectedMethod) ?? METHOD_OPTIONS[0]
  const displayDiscount =
    initialDraft?.discountAmount !== undefined
      ? initialDraft.discountAmount
      : booking.pricing.discountAmount
  const displayTotal =
    initialDraft?.previewTotal !== undefined
      ? initialDraft.previewTotal
      : booking.pricing.totalPrice

  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <BookingStepper currentStep="payment" />
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-extrabold text-text-primary">Simulated Payment</h1>
        <Link
          to={`/checkout/${booking.bookingId}`}
          className="text-sm font-semibold text-crimson hover:underline"
        >
          ‹ Back to Booking Summary
        </Link>
      </div>

      {/* Mandatory Sandbox Amber Banner */}
      <div
        role="note"
        className="rounded-xl border border-seat-filling-fast/45 bg-warning-bg px-4 py-3 text-sm font-bold text-warning"
      >
        Demo Payment Sandbox — No Real Money Charged (Mode: MOCK)
      </div>

      <HoldCountdownBanner remainingSeconds={remainingSeconds} expired={isExpired} />

      <div className="grid gap-6 lg:grid-cols-12">
        <Card className="space-y-5 lg:col-span-7">
          <div>
            <h2 className="text-base font-bold text-text-primary">
              Select Payment Method
            </h2>
            <p className="mt-1 text-xs text-text-secondary">
              All methods use the internal MockPaymentProvider (MOCK_GATEWAY).
            </p>
          </div>

          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4" role="tablist" aria-label="Payment method options">
            {METHOD_OPTIONS.map((option) => {
              const active = option.id === selectedMethod
              return (
                <button
                  key={option.id}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  disabled={processing || isExpired}
                  onClick={() => setSelectedMethod(option.id)}
                  className={cn(
                    'rounded-lg border px-3 py-2 text-xs font-semibold transition-colors',
                    active
                      ? 'border-crimson bg-crimson-soft text-crimson'
                      : 'border-border bg-surface text-text-secondary hover:text-text-primary',
                  )}
                >
                  {option.tabLabel}
                </button>
              )
            })}
          </div>

          <div className="rounded-xl border border-border bg-surface-subtle p-4">
            <p className="text-sm font-bold text-text-primary">{activeMethod.demoLabel}</p>
            <p className="mt-1 text-xs text-text-secondary">{activeMethod.description}</p>
            <div className="mt-3 flex flex-wrap gap-2 text-xs text-text-secondary">
              <Badge variant="neutral">Delivery: {deliveryMode.replaceAll('_', ' ')}</Badge>
              {(couponCode ?? booking.pricing.couponCode) && (
                <Badge variant="success">
                  Promo: {couponCode ?? booking.pricing.couponCode}
                </Badge>
              )}
            </div>
          </div>

          <div className="space-y-3 border-t border-border pt-4">
            <p className="text-xs font-bold tracking-wide text-text-secondary uppercase">
              Choose Simulated Payment Outcome
            </p>

            <Button
              size="lg"
              className="w-full"
              loading={processing}
              disabled={isExpired}
              onClick={() => void handleSimulateOutcome('SUCCESS')}
            >
              Pay {formatInr(displayTotal)} (Simulate Success)
            </Button>

            <div className="grid gap-2 sm:grid-cols-3">
              <Button
                variant="secondary"
                size="sm"
                disabled={processing || isExpired}
                onClick={() => void handleSimulateOutcome('FAILED')}
              >
                Simulate Failed
              </Button>
              <Button
                variant="secondary"
                size="sm"
                disabled={processing || isExpired}
                onClick={() => void handleSimulateOutcome('CANCELLED')}
              >
                Cancel Payment
              </Button>
              <Button
                variant="secondary"
                size="sm"
                disabled={processing || isExpired}
                onClick={() => void handleSimulateOutcome('TIMED_OUT')}
              >
                Simulate Timeout
              </Button>
            </div>
          </div>
        </Card>

        <div className="space-y-4 lg:col-span-5">
          <PriceBreakdownCard
            ticketSubtotal={booking.pricing.ticketSubtotal}
            convenienceFee={booking.pricing.convenienceFee}
            discountAmount={displayDiscount}
            totalPrice={displayTotal}
            couponCode={couponCode ?? booking.pricing.couponCode}
            seatCount={booking.seats.length}
          />
          <Card>
            <p className="text-xs font-semibold text-text-secondary">
              {booking.show.movieTitle} · {booking.show.theaterName}
            </p>
            <p className="mt-1 text-xs text-text-secondary">
              Seats: {booking.seats.map((s) => s.seatNumber).join(', ')}
            </p>
          </Card>
        </div>
      </div>

      {/* 1.2s Processing Modal */}
      <Modal
        open={processing}
        onClose={() => {}}
        dismissible={false}
        closeOnBackdropClick={false}
        title="Processing Demo Payment..."
        size="sm"
      >
        <div className="flex flex-col items-center gap-3 py-4 text-center">
          <Spinner size="lg" label="Contacting Mock Payment Provider" />
          <p className="text-sm font-semibold text-text-primary">
            Contacting Mock Payment Provider...
          </p>
          <p className="text-xs text-text-secondary">
            Simulating {activeMethod.demoLabel} outcome safely without charging any money.
          </p>
        </div>
      </Modal>

      <HoldExpiredModal
        open={isExpired}
        showId={booking.show.showId}
        onChooseSeatsAgain={() =>
          navigate(`/shows/${booking.show.showId}/seats`, { replace: true })
        }
      />
    </div>
  )
}

export default PaymentPage
