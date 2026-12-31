import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { Elements, PaymentElement, useElements, useStripe } from '@stripe/react-stripe-js'
import { loadStripe, type Stripe } from '@stripe/stripe-js'
import {
  createStripeCheckoutSession,
  createStripeIntent,
  getBookingDetail,
  getStripeConfig,
  getStripePaymentStatus,
  simulatePayment,
} from '../../api'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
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
import { isNative } from '../../platform'
import { clearGuestSeatSelection } from '../../lib/guestSeatSelection'
import {
  clearActionIdempotencyKey,
  getOrCreateActionIdempotencyKey,
} from '../../lib/idempotency'
import { formatInr } from '../../lib/money'
import type {
  BookingDetailDto,
  CreateStripeIntentResponse,
  StripeConfigResponse,
  StripePaymentStatusResponse,
  TicketDeliveryMode,
} from '../../types'

const stripePromiseCache = new Map<string, Promise<Stripe | null>>()

function getStripePromise(publishableKey: string): Promise<Stripe | null> {
  let cached = stripePromiseCache.get(publishableKey)
  if (!cached) {
    cached = loadStripe(publishableKey)
    stripePromiseCache.set(publishableKey, cached)
  }
  return cached
}

interface StripeCheckoutFormProps {
  amount: number
  bookingId: number
  disabled: boolean
  onConfirmSuccess: () => void
  onDecline: (message: string) => void
  onProcessingChange: (processing: boolean) => void
}

function StripeCheckoutForm({
  amount,
  bookingId,
  disabled,
  onConfirmSuccess,
  onDecline,
  onProcessingChange,
}: StripeCheckoutFormProps) {
  const stripe = useStripe()
  const elements = useElements()
  const [submitting, setSubmitting] = useState(false)
  const [elementReady, setElementReady] = useState(false)

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (!stripe || !elements || submitting || disabled) return

    setSubmitting(true)
    onProcessingChange(true)
    try {
      const returnOrigin = isNative()
        ? 'https://cinepulse-frontend.adityapandya4729.workers.dev'
        : window.location.origin
      const result = await stripe.confirmPayment({
        elements,
        redirect: 'if_required',
        confirmParams: {
          return_url: `${returnOrigin}/bookings/${bookingId}/confirmation`,
        },
      })

      if (result.error) {
        const msg =
          result.error.message ||
          'Your card was declined. Please check your details and try again.'
        onDecline(msg)
        return
      }

      const status = result.paymentIntent?.status
      if (status === 'canceled') {
        onDecline('Payment was cancelled. Your seats are still on hold — you can retry.')
        return
      }
      if (status === 'requires_payment_method') {
        onDecline('Authentication failed or was cancelled. Please try again or use another card.')
        return
      }

      onConfirmSuccess()
    } catch {
      const msg = 'Unable to confirm payment with Stripe. Your hold is still active — please retry.'
      onDecline(msg)
    } finally {
      setSubmitting(false)
      onProcessingChange(false)
    }
  }

  return (
    <form onSubmit={(e) => void handleSubmit(e)} className="space-y-4">
      <div className="rounded-xl border border-border bg-surface p-3">
        {!elementReady && (
          <div className="flex items-center gap-2 py-4 text-xs text-text-secondary">
            <Spinner size="sm" label="Loading Stripe Payment Element" />
            <span>Loading secure card form…</span>
          </div>
        )}
        <PaymentElement
          onReady={() => setElementReady(true)}
          options={{ layout: 'tabs' }}
        />
      </div>

      <Button
        type="submit"
        size="lg"
        className="w-full"
        loading={submitting}
        disabled={disabled || !stripe || !elements || !elementReady}
        onClick={(e) => {
          e.preventDefault()
          void handleSubmit(e)
        }}
      >
        {submitting ? 'Processing Payment…' : `Pay ${formatInr(amount)}`}
      </Button>
    </form>
  )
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

  const deliveryMode: TicketDeliveryMode =
    initialDraft?.deliveryMode ?? user?.ticketMode ?? 'M_TICKET'
  const couponCode = initialDraft?.couponCode ?? null

  const [stripeConfig, setStripeConfig] = useState<StripeConfigResponse | null>(null)
  const [configError, setConfigError] = useState<string | null>(null)
  const [intentData, setIntentData] = useState<CreateStripeIntentResponse | null>(null)
  const [creatingIntent, setCreatingIntent] = useState(false)
  const [intentError, setIntentError] = useState<string | null>(null)
  const [processing, setProcessing] = useState(false)
  const [polling, setPolling] = useState(false)
  const [declineMessage, setDeclineMessage] = useState<string | null>(null)
  const [retrySeq, setRetrySeq] = useState(0)
  const [holdExpiredError, setHoldExpiredError] = useState(false)
  const [needsRefundState, setNeedsRefundState] = useState<StripePaymentStatusResponse | null>(null)
  const [mockSubmitting, setMockSubmitting] = useState(false)
  const [checkoutRedirecting, setCheckoutRedirecting] = useState(false)
  const initStartedForSeqRef = useRef<number | null>(null)
  const checkoutCancelled = new URLSearchParams(location.search).get('cancelled') === '1'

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

  const isExpired =
    !needsRefundState &&
    (holdExpiredError ||
      booking?.status === 'EXPIRED' ||
      (booking?.status === 'HOLD' && expired))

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
    if (booking?.status === 'CONFIRMED') {
      navigate(`/bookings/${booking.bookingId}/confirmation`, { replace: true })
    }
  }, [booking, navigate])

  useEffect(() => {
    const controller = new AbortController()
    getStripeConfig(controller.signal)
      .then((cfg) => {
        setStripeConfig(cfg)
        if (!cfg.enabled || !cfg.publishableKey) {
          setConfigError(null)
        }
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return
        const apiErr = isApiError(err) ? err : normalizeApiError(err)
        setConfigError(apiErr.detail)
      })
    return () => controller.abort()
  }, [])

  const isMockMode = Boolean(stripeConfig && (!stripeConfig.enabled || !stripeConfig.publishableKey))

  const handleHostedCheckout = async () => {
    if (!booking || booking.status !== 'HOLD' || isExpired || checkoutRedirecting) return
    const activeCoupon = couponCode ?? booking.pricing.couponCode ?? null
    const idempotencyKey = getOrCreateActionIdempotencyKey(
      `stripe-checkout:${booking.bookingId}:${activeCoupon ?? 'NONE'}:${deliveryMode}:${retrySeq}`,
    )
    setCheckoutRedirecting(true)
    setIntentError(null)
    try {
      const session = await createStripeCheckoutSession(
        {
          bookingId: booking.bookingId,
          couponCode: activeCoupon,
          deliveryMode,
          returnBaseUrl: isNative() ? undefined : window.location.origin,
        },
        idempotencyKey,
      )
      if (!session.checkoutUrl) {
        throw new Error('Stripe did not return a Checkout URL')
      }
      window.location.assign(session.checkoutUrl)
    } catch (err: unknown) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.code === 'BOOKING_EXPIRED' || apiErr.code === 'HOLD_EXPIRED') {
        setHoldExpiredError(true)
      } else {
        setIntentError(apiErr.detail)
      }
      setCheckoutRedirecting(false)
    }
  }

  const handleMockDemoPay = async () => {
    if (!booking || booking.status !== 'HOLD' || isExpired || mockSubmitting) return
    const activeCoupon = couponCode ?? booking.pricing.couponCode ?? null
    const idempotencyKey = getOrCreateActionIdempotencyKey(
      `mock:${booking.bookingId}:${activeCoupon ?? 'NONE'}:${deliveryMode}`,
    )
    setMockSubmitting(true)
    setIntentError(null)
    try {
      await simulatePayment(
        {
          bookingId: booking.bookingId,
          paymentMethod: 'CARD',
          couponCode: activeCoupon,
          deliveryMode,
          simulateOutcome: 'SUCCESS',
        },
        idempotencyKey,
      )
      clearActionIdempotencyKey(`mock:${booking.bookingId}:${activeCoupon ?? 'NONE'}:${deliveryMode}`)
      clearCheckoutDraft(booking.bookingId)
      clearGuestSeatSelection()
      navigate(`/bookings/${booking.bookingId}/confirmation`, { replace: true })
    } catch (err: unknown) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.code === 'BOOKING_EXPIRED' || apiErr.code === 'HOLD_EXPIRED') {
        setHoldExpiredError(true)
      } else {
        setIntentError(apiErr.detail)
      }
    } finally {
      setMockSubmitting(false)
    }
  }

  const initPaymentIntent = useCallback(
    async (seq: number) => {
      if (!booking || !stripeConfig?.enabled || booking.status !== 'HOLD' || isExpired) return
      const activeCoupon = couponCode ?? booking.pricing.couponCode ?? null
      const intentKeyScope = `stripe:${booking.bookingId}:${activeCoupon ?? 'NONE'}:${deliveryMode}:${seq}`
      const idempotencyKey = getOrCreateActionIdempotencyKey(intentKeyScope)

      setCreatingIntent(true)
      setIntentError(null)
      setDeclineMessage(null)
      try {
        const created = await createStripeIntent(
          {
            bookingId: booking.bookingId,
            couponCode: activeCoupon,
            deliveryMode,
          },
          idempotencyKey,
        )
        setIntentData(created)
      } catch (err: unknown) {
        const apiErr = isApiError(err) ? err : normalizeApiError(err)
        if (apiErr.code === 'HOLD_EXPIRED') {
          clearActionIdempotencyKey(intentKeyScope)
          setHoldExpiredError(true)
        } else {
          setIntentError(apiErr.detail)
        }
      } finally {
        setCreatingIntent(false)
      }
    },
    [booking, stripeConfig?.enabled, isExpired, couponCode, deliveryMode],
  )

  useEffect(() => {
    if (!booking || !stripeConfig?.enabled || booking.status !== 'HOLD' || isExpired) return
    if (initStartedForSeqRef.current === retrySeq) return
    initStartedForSeqRef.current = retrySeq
    void initPaymentIntent(retrySeq)
  }, [booking, stripeConfig?.enabled, isExpired, retrySeq, initPaymentIntent])

  const applyPaymentStatus = useCallback(
    (statusRes: StripePaymentStatusResponse) => {
      if (statusRes.paymentStatus === 'SUCCESS' && statusRes.bookingStatus === 'CONFIRMED') {
        setPolling(false)
        clearCheckoutDraft(statusRes.bookingId)
        clearGuestSeatSelection()
        navigate(`/bookings/${statusRes.bookingId}/confirmation`, { replace: true })
        return true
      }
      if (statusRes.paymentStatus === 'NEEDS_REFUND') {
        setPolling(false)
        setNeedsRefundState(statusRes)
        return true
      }
      if (statusRes.paymentStatus === 'FAILED' || statusRes.paymentStatus === 'CANCELLED') {
        setPolling(false)
        setDeclineMessage(
          'Your card payment did not complete. Your seats are still on hold — you can retry with another card.',
        )
        return true
      }
      return false
    },
    [navigate],
  )

  useEffect(() => {
    if (!polling || !intentData) return
    let cancelled = false

    const pollOnce = async () => {
      try {
        const res = await getStripePaymentStatus(intentData.paymentId)
        if (!cancelled) {
          applyPaymentStatus(res)
        }
      } catch {
        // Transient network hiccup; keep polling while hold is active
      }
    }

    void pollOnce()
    const timer = window.setInterval(() => {
      void pollOnce()
    }, 1500)

    return () => {
      cancelled = true
      window.clearInterval(timer)
    }
  }, [polling, intentData, applyPaymentStatus])

  const handleRetry = () => {
    setDeclineMessage(null)
    setIntentData(null)
    setPolling(false)
    initStartedForSeqRef.current = null
    setRetrySeq((prev) => prev + 1)
  }

  const publishableKey = stripeConfig?.publishableKey ?? null
  const stripePromise = useMemo(
    () => (publishableKey ? getStripePromise(publishableKey) : null),
    [publishableKey],
  )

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

  if (needsRefundState) {
    return (
      <div className="mx-auto max-w-2xl space-y-5">
        <Card className="space-y-4 border-danger/40">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h1 className="text-2xl font-extrabold text-text-primary">
              Late Payment Flagged for Refund
            </h1>
            <Badge variant="danger">NEEDS REFUND</Badge>
          </div>
          <p className="text-sm text-text-secondary">
            Your payment completed after the 10-minute seat hold expired, so the seats were not
            booked. An automatic Stripe refund has been initiated.
          </p>
          <dl className="grid gap-3 rounded-xl border border-border bg-surface-subtle p-4 text-xs sm:grid-cols-2">
            <div>
              <dt className="font-semibold text-text-secondary">Transaction Reference</dt>
              <dd className="mt-0.5 font-mono font-bold text-text-primary">
                {needsRefundState.transactionRef}
              </dd>
            </div>
            <div>
              <dt className="font-semibold text-text-secondary">PaymentIntent</dt>
              <dd className="mt-0.5 font-mono font-bold text-text-primary">
                {needsRefundState.paymentIntentId ?? 'Recorded'}
              </dd>
            </div>
          </dl>
          <div className="flex flex-wrap gap-3 pt-2">
            <Button onClick={() => navigate(`/shows/${booking.show.showId}/seats`)}>
              Select Seats Again
            </Button>
            <Link
              to="/bookings"
              className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
            >
              My Bookings
            </Link>
          </div>
        </Card>
      </div>
    )
  }

  const displayDiscount =
    initialDraft?.discountAmount !== undefined
      ? initialDraft.discountAmount
      : booking.pricing.discountAmount
  const displayTotal =
    intentData?.amount !== undefined
      ? intentData.amount
      : initialDraft?.previewTotal !== undefined
        ? initialDraft.previewTotal
        : booking.pricing.totalPrice

  return (
    <div className="mx-auto min-w-0 max-w-4xl space-y-5 pb-[calc(2rem+env(safe-area-inset-bottom,0px))]">
      <BookingStepper currentStep="payment" />
      <div className="flex flex-wrap items-center gap-3 text-xs font-semibold">
        <Link
          to={`/checkout/${booking.bookingId}`}
          className="text-crimson hover:underline"
        >
          ‹ Back to Booking Summary
        </Link>
        <Link to="/" className="text-text-secondary hover:text-text-primary">
          Home
        </Link>
        <Link to="/bookings" className="text-text-secondary hover:text-text-primary">
          My Bookings
        </Link>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2.5">
          <h1 className="text-2xl font-extrabold text-text-primary">Card Payment</h1>
          <Badge variant="info">Stripe test mode</Badge>
        </div>
      </div>

      <div
        role="note"
        className="rounded-xl border border-info/35 bg-info-bg px-4 py-3 text-sm font-semibold text-info"
      >
        Stripe test mode, no real money is charged. Card details go directly to Stripe.
      </div>

      <HoldCountdownBanner remainingSeconds={remainingSeconds} expired={isExpired} />

      <div className="grid min-w-0 gap-6 lg:grid-cols-12">
        <Card className="min-w-0 space-y-4 lg:col-span-7">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-base font-bold text-text-primary">
              Enter Card Details
            </h2>
            <Badge variant="neutral">Delivery: {deliveryMode.replaceAll('_', ' ')}</Badge>
          </div>

          {configError && (
            <div
              role="alert"
              className="rounded-lg border border-danger/35 bg-danger-bg px-3 py-3 text-xs font-semibold text-danger"
            >
              {configError}
            </div>
          )}

          {intentError && (
            <div className="space-y-2 rounded-lg border border-danger/35 bg-danger-bg p-3 text-xs text-danger">
              <p className="font-semibold">{intentError}</p>
              <Button variant="secondary" size="sm" onClick={handleRetry} disabled={isExpired}>
                Retry
              </Button>
            </div>
          )}

          {declineMessage && (
            <div
              role="alert"
              className="space-y-2 rounded-lg border border-seat-filling-fast/45 bg-warning-bg p-3 text-xs text-warning"
            >
              <p className="font-semibold">{declineMessage}</p>
              <Button variant="secondary" size="sm" onClick={handleRetry} disabled={isExpired}>
                Try Again with Another Card
              </Button>
            </div>
          )}

          {(creatingIntent || (!stripeConfig && !configError)) && (
            <div
              role="status"
              className="flex items-center gap-2 rounded-xl border border-border bg-surface-subtle p-4 text-sm text-text-secondary"
            >
              <Spinner size="sm" label="Initializing Stripe payment" />
              <span>Preparing secure Stripe payment session…</span>
            </div>
          )}

          {processing && !polling && (
            <div
              role="status"
              className="flex items-center gap-2 rounded-lg border border-info/30 bg-info-bg px-3 py-2 text-xs font-semibold text-info"
            >
              <Spinner size="sm" label="Processing payment" />
              <span>Processing payment with Stripe…</span>
            </div>
          )}

          {polling && intentData && (
            <div
              role="status"
              className="flex items-center justify-between gap-2 rounded-lg border border-info/30 bg-info-bg px-3 py-2 text-xs font-semibold text-info"
            >
              <span>Confirming booking for {intentData.transactionRef}…</span>
              <Spinner size="sm" label="Confirming booking" />
            </div>
          )}

          {checkoutCancelled && (
            <div
              role="note"
              className="rounded-lg border border-seat-filling-fast/45 bg-warning-bg px-3 py-2.5 text-xs font-semibold text-warning"
            >
              Stripe Checkout was cancelled. Your seats remain held until the timer expires — try
              again below.
            </div>
          )}

          {!configError && !isMockMode && (
            <div className="rounded-xl border border-border bg-surface-subtle p-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-xs text-text-secondary">
                  Prefer Stripe&apos;s hosted INR Checkout page (billing address included)?
                </p>
                <Button
                  type="button"
                  variant="secondary"
                  size="sm"
                  loading={checkoutRedirecting}
                  disabled={isExpired || processing || checkoutRedirecting}
                  onClick={handleHostedCheckout}
                >
                  Open Stripe Checkout
                </Button>
              </div>
            </div>
          )}

          {!configError && isMockMode && (
            <div className="space-y-3 rounded-xl border border-border bg-surface-subtle p-4">
              <p className="text-sm text-text-secondary">
                Test checkout mode is active — no real money is charged.
              </p>
              <Button
                type="button"
                variant="primary"
                size="lg"
                className="w-full"
                loading={mockSubmitting}
                disabled={isExpired || mockSubmitting}
                onClick={handleMockDemoPay}
              >
                Pay {formatInr(displayTotal)}
              </Button>
            </div>
          )}

          {!configError &&
            !isMockMode &&
            !creatingIntent &&
            intentData?.clientSecret &&
            stripePromise &&
            !polling && (
              <Elements
                stripe={stripePromise}
                options={{
                  clientSecret: intentData.clientSecret,
                  appearance: {
                    theme:
                      typeof document !== 'undefined' &&
                      document.documentElement.getAttribute('data-theme') === 'pure-light'
                        ? 'stripe'
                        : 'night',
                  },
                }}
              >
                <StripeCheckoutForm
                  amount={intentData.amount}
                  bookingId={booking.bookingId}
                  disabled={isExpired || processing}
                  onProcessingChange={setProcessing}
                  onDecline={(msg) => setDeclineMessage(msg)}
                  onConfirmSuccess={() => {
                    setDeclineMessage(null)
                    setPolling(true)
                  }}
                />
              </Elements>
            )}
        </Card>

        <div className="min-w-0 space-y-4 lg:col-span-5">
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
            <p className="mt-2 text-[11px] text-text-muted">
              Final charge amount is calculated server-side in INR paise.
            </p>
          </Card>
        </div>
      </div>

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
