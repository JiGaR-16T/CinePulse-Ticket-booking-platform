import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { cancelBookingHold, getBookingDetail, getMyProfile, getYoupiConfig, updateMyProfile } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import { DemoBadge } from '../../components/common/DemoBadge'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Checkbox, Radio } from '../../components/ui/CheckboxRadioToggle'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { normalizeWhatsappE164, validateWhatsappNumber } from '../../features/auth/authValidation'
import { PosterImage } from '../../features/discovery/PosterImage'
import { type AppliedCouponPreview, CouponBox } from '../../features/booking/CouponBox'
import { HoldCountdownBanner } from '../../features/booking/HoldCountdownBanner'
import { HoldExpiredModal } from '../../features/booking/HoldExpiredModal'
import { PriceBreakdownCard } from '../../features/booking/PriceBreakdownCard'
import { useAsync } from '../../hooks/useAsync'
import { useServerCountdown } from '../../hooks/useServerCountdown'
import { getCheckoutDraft, saveCheckoutDraft } from '../../lib/checkoutDraftStore'
import { formatShowDateAndTime } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type {
  BookingDetailDto,
  PaymentMethod,
  TicketDeliveryMode,
  UserProfileDto,
  YoupiConfigResponse,
} from '../../types'

const PAYMENT_METHOD_LABELS: ReadonlyArray<{ value: PaymentMethod; label: string; hint: string }> = [
  { value: 'UPI', label: 'UPI (Demo)', hint: 'Instant simulated UPI approval' },
  { value: 'CARD', label: 'Credit / Debit Card (Demo)', hint: 'No card number or CVV needed' },
  { value: 'NET_BANKING', label: 'Net Banking (Demo)', hint: 'Simulated bank gateway' },
  { value: 'WALLET', label: 'Mobile Wallet (Demo)', hint: 'Simulated wallet transfer' },
]

export function CheckoutPage() {
  const { bookingId } = useParams<{ bookingId: string }>()
  const parsedBookingId = Number.parseInt(bookingId ?? '', 10)
  const validBookingId = Number.isInteger(parsedBookingId) && parsedBookingId > 0

  const navigate = useNavigate()
  const { user } = useAuth()
  const { showToast } = useToast()

  const existingDraft = validBookingId ? getCheckoutDraft(parsedBookingId) : null

  const [deliveryMode, setDeliveryMode] = useState<TicketDeliveryMode>(
    () => existingDraft?.deliveryMode ?? user?.ticketMode ?? 'M_TICKET',
  )
  const [paymentMethod, setPaymentMethod] = useState<PaymentMethod>(
    () => existingDraft?.paymentMethod ?? 'UPI',
  )
  const [appliedCoupon, setAppliedCoupon] = useState<AppliedCouponPreview | null>(null)
  const [releaseModalOpen, setReleaseModalOpen] = useState(false)
  const [releasing, setReleasing] = useState(false)
  const [forcedExpired, setForcedExpired] = useState(false)
  const [waCountryCode, setWaCountryCode] = useState('+91')
  const [whatsappInput, setWhatsappInput] = useState('')
  const [whatsappConsent, setWhatsappConsent] = useState(false)
  const [savingWhatsapp, setSavingWhatsapp] = useState(false)
  const [whatsappError, setWhatsappError] = useState<string | null>(null)
  const [youpiConfig, setYoupiConfig] = useState<YoupiConfigResponse>(() => ({
    enabled: import.meta.env.VITE_YOUPI_ENABLED === 'true',
    portalUrl: import.meta.env.VITE_YOUPI_PORTAL_URL || null,
  }))

  useEffect(() => {
    const controller = new AbortController()
    getYoupiConfig(controller.signal)
      .then((cfg) => {
        setYoupiConfig(cfg)
        if (cfg.enabled) {
          setPaymentMethod('UPI')
        }
      })
      .catch(() => {})
    return () => controller.abort()
  }, [])

  const loadBooking = useCallback(
    (signal: AbortSignal) => getBookingDetail(parsedBookingId, signal),
    [parsedBookingId],
  )
  const loadProfile = useCallback((signal: AbortSignal) => getMyProfile().catch(() => {
    if (signal.aborted) throw new Error('Aborted')
    return null
  }), [])

  const {
    data: booking,
    error: bookingError,
    loading,
    refetch,
  } = useAsync<BookingDetailDto>(loadBooking, [parsedBookingId], { enabled: validBookingId })

  const { data: profile, refetch: refetchProfile } = useAsync<UserProfileDto | null>(loadProfile, [])

  const { remainingSeconds, expired } = useServerCountdown(
    booking?.holdExpiresAt,
    booking?.serverTime,
  )

  // Redirect non-owners safely away from another user's booking
  useEffect(() => {
    if (bookingError?.status === 403) {
      showToast({
        title: 'Access denied',
        description: 'You can only view your own bookings.',
        variant: 'danger',
      })
      navigate('/bookings', { replace: true })
    }
  }, [bookingError, navigate, showToast])

  useEffect(() => {
    if (!booking) return
    if (booking.status === 'CONFIRMED') {
      navigate(`/bookings/${booking.bookingId}/confirmation`, { replace: true })
    }
  }, [booking, navigate])

  const isExpired =
    forcedExpired ||
    booking?.status === 'EXPIRED' ||
    (booking?.status === 'HOLD' && expired)

  const effectiveDiscount = appliedCoupon
    ? appliedCoupon.discountAmount
    : booking?.pricing.discountAmount ?? 0
  const effectiveTotal = appliedCoupon
    ? appliedCoupon.finalTotal
    : booking?.pricing.totalPrice ?? 0
  const effectiveCouponCode = appliedCoupon?.code ?? booking?.pricing.couponCode ?? null

  const needsWhatsappSetup = Boolean(
    profile && (!profile.whatsappOptIn || !profile.whatsappNumber),
  )

  const handleSaveWhatsapp = async (): Promise<boolean> => {
    if (!profile) return false
    const e164 = normalizeWhatsappE164(waCountryCode, whatsappInput)
    const err = validateWhatsappNumber(e164)
    if (err) {
      setWhatsappError(err)
      return false
    }
    if (!whatsappConsent) {
      setWhatsappError('Please check the consent box to receive booking confirmations on WhatsApp')
      return false
    }
    setWhatsappError(null)
    setSavingWhatsapp(true)
    try {
      await updateMyProfile({
        name: profile.name,
        phone: profile.phone,
        ticketMode: profile.ticketMode,
        fbPreference: profile.fbPreference,
        whatsappNumber: e164,
        whatsappOptIn: true,
      })
      refetchProfile()
      showToast({ title: 'WhatsApp number saved', variant: 'success' })
      return true
    } catch (e) {
      const apiErr = isApiError(e) ? e : normalizeApiError(e)
      setWhatsappError(apiErr.detail)
      return false
    } finally {
      setSavingWhatsapp(false)
    }
  }

  const handleProceedToPayment = async () => {
    if (!booking || isExpired || booking.status !== 'HOLD') return
    if (needsWhatsappSetup) {
      const ok = await handleSaveWhatsapp()
      if (!ok) return
    }
    const nextDraft = {
      deliveryMode,
      couponCode: effectiveCouponCode,
      paymentMethod: youpiConfig.enabled ? 'UPI' : paymentMethod,
      discountAmount: effectiveDiscount,
      previewTotal: effectiveTotal,
    }
    saveCheckoutDraft(booking.bookingId, nextDraft)
    navigate(`/payment/${booking.bookingId}`, { state: nextDraft })
  }

  const handleConfirmReleaseSeats = async () => {
    if (!booking) return
    setReleasing(true)
    try {
      await cancelBookingHold(booking.bookingId)
      setReleaseModalOpen(false)
      showToast({ title: 'Seat hold released', variant: 'info' })
      navigate(`/shows/${booking.show.showId}/seats`, { replace: true })
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.status === 409) {
        setReleaseModalOpen(false)
        setForcedExpired(true)
      } else {
        showToast({
          title: 'Unable to release seats',
          description: apiErr.detail,
          variant: 'danger',
          requestId: apiErr.requestId,
        })
      }
    } finally {
      setReleasing(false)
    }
  }

  if (!validBookingId || bookingError?.status === 404) {
    return (
      <Card className="mx-auto max-w-lg text-center">
        <h1 className="text-xl font-bold text-text-primary">Booking not found</h1>
        <p className="mt-2 text-sm text-text-secondary">
          We could not find this booking hold. Please pick a showtime and select seats again.
        </p>
        <div className="mt-5">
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
        title="Unable to load checkout summary"
        error={bookingError}
        onRetry={refetch}
      />
    )
  }

  if (loading && !booking) {
    return (
      <div className="grid gap-6 lg:grid-cols-12" aria-busy="true">
        <Skeleton className="h-96 rounded-2xl lg:col-span-7" />
        <Skeleton className="h-96 rounded-2xl lg:col-span-5" />
      </div>
    )
  }

  if (!booking) return null

  if (booking.status !== 'HOLD' && booking.status !== 'EXPIRED' && booking.status !== 'CONFIRMED') {
    return (
      <Card className="mx-auto max-w-lg space-y-4 text-center">
        <Badge variant="danger">{booking.status}</Badge>
        <h1 className="text-xl font-bold text-text-primary">Hold no longer active</h1>
        <p className="text-sm text-text-secondary">
          This booking ({booking.bookingReference}) is currently {booking.status}.
        </p>
        <div className="flex justify-center gap-2">
          <Link
            to={`/shows/${booking.show.showId}/seats`}
            className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Choose Seats Again
          </Link>
          <Link
            to="/bookings"
            className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
          >
            My Bookings
          </Link>
        </div>
      </Card>
    )
  }

  const { date, time } = formatShowDateAndTime({
    localDate: booking.show.localDate,
    localTime: booking.show.localTime,
    startAtLocal: booking.show.startAtLocal,
    startAtUtc: booking.show.startAtUtc,
    timezone: booking.show.timezone,
  })

  const attendeeEmail = profile?.email ?? user?.email ?? '—'
  const attendeePhone = profile?.phone ?? 'Not provided'

  return (
    <div className="space-y-6 pb-20 md:pb-6">
      <BookingStepper currentStep="review" />
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h1 className="text-2xl font-extrabold text-text-primary">Booking Summary</h1>
          <p className="text-xs font-medium text-text-secondary">
            Booking Reference: <span className="font-bold">{booking.bookingReference}</span>
          </p>
        </div>
        <Button
          variant="secondary"
          size="sm"
          disabled={isExpired || releasing}
          onClick={() => setReleaseModalOpen(true)}
        >
          Release Seats
        </Button>
      </div>

      <HoldCountdownBanner remainingSeconds={remainingSeconds} expired={isExpired} />

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Left Column (60%) */}
        <div className="space-y-5 lg:col-span-7">
          <Card>
            <h2 className="text-base font-bold text-text-primary">Attendee Contact</h2>
            <dl className="mt-3 grid gap-3 text-sm sm:grid-cols-2">
              <div>
                <dt className="text-xs font-semibold text-text-secondary">Email</dt>
                <dd className="mt-0.5 font-medium text-text-primary">{attendeeEmail}</dd>
              </div>
              <div>
                <dt className="text-xs font-semibold text-text-secondary">Phone</dt>
                <dd className="mt-0.5 font-medium text-text-primary">{attendeePhone}</dd>
              </div>
            </dl>
          </Card>

          <Card>
            <h2 className="text-base font-bold text-text-primary">Ticket Delivery Mode</h2>
            <p className="mt-1 text-xs text-text-secondary">
              Choose how you would like to receive your pass upon confirmation.
            </p>
            <div className="mt-3 grid gap-3 sm:grid-cols-2" role="radiogroup" aria-label="Ticket delivery mode">
              <div className="rounded-xl border border-border p-3">
                <Radio
                  name="delivery-mode"
                  label="M-Ticket"
                  checked={deliveryMode === 'M_TICKET'}
                  disabled={isExpired}
                  onChange={() => setDeliveryMode('M_TICKET')}
                />
                <p className="mt-1 pl-6 text-xs text-text-secondary">
                  Digital QR pass stored safely in My Bookings.
                </p>
              </div>
              <div className="rounded-xl border border-border p-3">
                <Radio
                  name="delivery-mode"
                  label="Box Office Pickup"
                  checked={deliveryMode === 'BOX_OFFICE_PICKUP'}
                  disabled={isExpired}
                  onChange={() => setDeliveryMode('BOX_OFFICE_PICKUP')}
                />
                <p className="mt-1 pl-6 text-xs text-text-secondary">
                  Collect printed counter ticket with Ticket Code &amp; ID.
                </p>
              </div>
            </div>
          </Card>

          <CouponBox
            bookingId={booking.bookingId}
            appliedCoupon={appliedCoupon}
            onApplied={setAppliedCoupon}
            onRemoved={() => setAppliedCoupon(null)}
            onHoldExpired={() => setForcedExpired(true)}
            disabled={isExpired}
          />

          <Card>
            <div className="flex items-start justify-between gap-3">
              <div className="flex items-start gap-2.5">
                <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-crimson-soft text-crimson">
                  <AppIcon name="utensils" size={16} />
                </span>
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="text-sm font-bold text-text-primary">Food &amp; Beverages</h2>
                    <DemoBadge kind="coming-soon" />
                  </div>
                  <p className="mt-0.5 text-xs text-text-secondary">
                    In-seat snack &amp; beverage add-ons are coming in a future release.
                  </p>
                </div>
              </div>
            </div>
          </Card>

          {needsWhatsappSetup && (
            <Card className="border-warning/40 bg-warning/5">
              <div className="flex items-start justify-between gap-2">
                <div>
                  <h2 className="text-base font-bold text-text-primary">
                    WhatsApp Number Required for Ticket Confirmation
                  </h2>
                  <p className="mt-0.5 text-xs text-text-secondary">
                    Add your WhatsApp number and consent once to receive your digital ticket &amp; booking updates.
                  </p>
                </div>
                <Badge variant="warning">Required</Badge>
              </div>
              <div className="mt-3 space-y-3">
                <FormField
                  label="WhatsApp Number"
                  htmlFor="checkout-whatsapp"
                  required
                  error={whatsappError ?? undefined}
                >
                  <div className="flex gap-2">
                    <select
                      aria-label="WhatsApp country code"
                      value={waCountryCode}
                      disabled={savingWhatsapp}
                      onChange={(e) => setWaCountryCode(e.target.value)}
                      className="rounded-xl border border-border bg-bg-surface px-2.5 py-2 text-sm text-text-primary focus:border-accent-primary focus:outline-none"
                    >
                      <option value="+91">+91 (IN)</option>
                      <option value="+1">+1 (US/CA)</option>
                      <option value="+44">+44 (UK)</option>
                      <option value="+971">+971 (UAE)</option>
                      <option value="+65">+65 (SG)</option>
                    </select>
                    <Input
                      id="checkout-whatsapp-input"
                      aria-label="WhatsApp Number"
                      type="tel"
                      value={whatsappInput}
                      disabled={savingWhatsapp}
                      onChange={(e) => setWhatsappInput(e.target.value)}
                      placeholder="9876543210"
                      className="flex-1"
                    />
                  </div>
                </FormField>
                <Checkbox
                  id="checkout-whatsapp-consent"
                  checked={whatsappConsent}
                  disabled={savingWhatsapp}
                  onChange={(e) => setWhatsappConsent(e.target.checked)}
                  label="I consent to receive my CinePulse booking confirmation and ticket on WhatsApp"
                />
              </div>
            </Card>
          )}

          {youpiConfig.enabled ? (
            <Card>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-base font-bold text-text-primary">
                  Payment Method — YouPI PG (UPI)
                </h2>
                <Badge variant="success">UPI Instant Pay</Badge>
              </div>
              <p className="mt-1 text-xs text-text-secondary">
                Complete payment with WhatsApp OTP and UPI QR on the next step for instant ticket confirmation.
              </p>
              <div className="mt-3 rounded-xl border border-crimson bg-crimson-soft/40 p-3">
                <Radio
                  name="payment-method"
                  label="UPI (YouPI PG — QR & WhatsApp Verification)"
                  checked
                  disabled={isExpired}
                  onChange={() => setPaymentMethod('UPI')}
                />
                <p className="mt-1 pl-6 text-xs text-text-secondary">
                  Supports any UPI app (GPay, PhonePe, Paytm, BHIM) via scanned QR.
                </p>
              </div>
            </Card>
          ) : (
            <Card>
              <h2 className="text-base font-bold text-text-primary">
                Demo Payment Method (Mode: MOCK)
              </h2>
              <p className="mt-1 text-xs text-text-secondary">
                No real card numbers, CVVs, or UPI PINs are ever collected.
              </p>
              <div className="mt-3 grid gap-2.5 sm:grid-cols-2" role="radiogroup" aria-label="Payment method">
                {PAYMENT_METHOD_LABELS.map((item) => (
                  <div key={item.value} className="rounded-xl border border-border p-3">
                    <Radio
                      name="payment-method"
                      label={item.label}
                      checked={paymentMethod === item.value}
                      disabled={isExpired}
                      onChange={() => setPaymentMethod(item.value)}
                    />
                    <p className="mt-1 pl-6 text-xs text-text-secondary">{item.hint}</p>
                  </div>
                ))}
              </div>
            </Card>
          )}
        </div>

        {/* Right Column (40%) */}
        <div className="space-y-5 lg:col-span-5">
          <Card>
            <div className="flex gap-4">
              <div className="w-20 shrink-0">
                <PosterImage src={booking.show.posterUrl} title={booking.show.movieTitle} />
              </div>
              <div className="min-w-0 flex-1 space-y-1">
                <h2 className="text-base font-bold text-text-primary">
                  {booking.show.movieTitle}
                </h2>
                <p className="text-xs font-medium text-text-secondary">
                  {[booking.show.certification, booking.show.formatCode, booking.show.languageName]
                    .filter(Boolean)
                    .join(' · ')}
                </p>
                <p className="text-xs text-text-secondary">
                  {booking.show.theaterName} · {booking.show.screenName}
                </p>
                <p className="text-xs font-semibold text-text-primary">
                  {date} · {time}
                </p>
              </div>
            </div>

            <div className="mt-4 border-t border-border pt-3">
              <p className="mb-2 text-xs font-semibold text-text-secondary uppercase">
                Locked Seats ({booking.seats.length})
              </p>
              <div className="flex flex-wrap gap-1.5">
                {booking.seats.map((seat) => (
                  <Badge key={seat.seatId} variant="neutral">
                    {seat.seatNumber} ({seat.seatCategory}) · {formatInr(seat.seatPrice)}
                  </Badge>
                ))}
              </div>
            </div>
          </Card>

          <PriceBreakdownCard
            ticketSubtotal={booking.pricing.ticketSubtotal}
            convenienceFee={booking.pricing.convenienceFee}
            discountAmount={effectiveDiscount}
            totalPrice={effectiveTotal}
            couponCode={effectiveCouponCode}
            seatCount={booking.seats.length}
          />

          <div className="hidden space-y-2 md:block">
            <Button
              size="lg"
              className="w-full"
              disabled={isExpired}
              onClick={handleProceedToPayment}
            >
              {youpiConfig.enabled
                ? `Proceed to UPI Payment (${formatInr(effectiveTotal)})`
                : `Proceed to Pay ${formatInr(effectiveTotal)}`}
            </Button>
            <Button
              variant="secondary"
              size="md"
              className="w-full"
              disabled={isExpired || releasing}
              onClick={() => setReleaseModalOpen(true)}
            >
              Release Seats / Cancel Hold
            </Button>
          </div>
        </div>
      </div>

      {/* Pinned mobile pay bar */}
      <div className="fixed right-0 bottom-0 left-0 z-30 border-t border-border bg-surface px-4 py-3 shadow-lg md:hidden">
        <div className="flex items-center justify-between gap-3">
          <div>
            <p className="text-xs text-text-secondary">Order Total</p>
            <p className="text-base font-extrabold text-text-primary tabular-nums">
              {formatInr(effectiveTotal)}
            </p>
          </div>
          <Button disabled={isExpired} onClick={handleProceedToPayment}>
            {youpiConfig.enabled
              ? `Pay with UPI (${formatInr(effectiveTotal)})`
              : `Proceed to Pay ${formatInr(effectiveTotal)}`}
          </Button>
        </div>
      </div>

      <Modal
        open={releaseModalOpen}
        onClose={() => setReleaseModalOpen(false)}
        title="Release held seats?"
        size="sm"
      >
        <div className="space-y-4">
          <p className="text-sm text-text-secondary">
            Releasing seats will cancel your 10-minute hold immediately and return these seats to
            general availability.
          </p>
          <div className="flex justify-end gap-2">
            <Button
              variant="secondary"
              disabled={releasing}
              onClick={() => setReleaseModalOpen(false)}
            >
              Keep Hold
            </Button>
            <Button
              variant="danger"
              loading={releasing}
              onClick={() => void handleConfirmReleaseSeats()}
            >
              Confirm Release
            </Button>
          </div>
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

export default CheckoutPage
