import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { getBookingDetail, getBookingTicket, getMyNotifications, getTelegramLink } from '../../api'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { DigitalTicketStub } from '../../features/booking/DigitalTicketStub'
import { PriceBreakdownCard } from '../../features/booking/PriceBreakdownCard'
import { WhatsAppConfirmationCard } from '../../features/booking/WhatsAppConfirmationCard'
import { useAsync } from '../../hooks/useAsync'
import { clearCheckoutDraft } from '../../lib/checkoutDraftStore'
import { formatUtcInstant } from '../../lib/date'
import { clearGuestSeatSelection } from '../../lib/guestSeatSelection'
import { isNonFinalWhatsAppStatus } from '../../lib/notificationMeta'
import type {
  BookingDetailDto,
  CustomerTicketResponse,
  NotificationDto,
} from '../../types'

const MAX_WA_POLLS = 10
const WA_POLL_MS = 3000

export function BookingConfirmationPage() {
  const { bookingId } = useParams<{ bookingId: string }>()
  const parsedBookingId = Number.parseInt(bookingId ?? '', 10)
  const validBookingId = Number.isInteger(parsedBookingId) && parsedBookingId > 0

  const navigate = useNavigate()
  const { showToast } = useToast()

  const [notifications, setNotifications] = useState<NotificationDto[]>([])
  const [waPollCount, setWaPollCount] = useState(0)
  const [tgLoading, setTgLoading] = useState(false)

  const handleSendToTelegram = async () => {
    if (!validBookingId) return
    setTgLoading(true)
    try {
      const res = await getTelegramLink(parsedBookingId)
      if (!res.enabled || !res.deepLink) {
        showToast({
          title: 'Telegram unavailable',
          description: 'Telegram bot notifications are not enabled right now.',
          variant: 'danger',
        })
        return
      }
      window.open(res.deepLink, '_blank', 'noopener,noreferrer')
      showToast({
        title: res.linked ? 'Sent to your Telegram' : 'Tap Start in Telegram',
        description: res.linked
          ? 'Open Telegram to view your ticket (tap Start to refresh the link).'
          : 'Tap Start in @' + res.botUsername + ' to receive this ticket and all future ones.',
        variant: 'success',
      })
    } catch {
      showToast({
        title: 'Unable to open Telegram link',
        description: 'Please try again in a moment.',
        variant: 'danger',
      })
    } finally {
      setTgLoading(false)
    }
  }

  useEffect(() => {
    clearGuestSeatSelection()
    if (validBookingId) {
      clearCheckoutDraft(parsedBookingId)
    }
  }, [validBookingId, parsedBookingId])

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

  const isConfirmedPaid =
    booking?.status === 'CONFIRMED' && booking.payment?.paymentStatus === 'SUCCESS'

  const loadTicket = useCallback(
    (signal: AbortSignal) => getBookingTicket(parsedBookingId, signal),
    [parsedBookingId],
  )
  const { data: ticket } = useAsync<CustomerTicketResponse>(
    loadTicket,
    [parsedBookingId, isConfirmedPaid],
    { enabled: validBookingId && Boolean(isConfirmedPaid) },
  )

  useEffect(() => {
    if (bookingError?.status === 403) {
      showToast({
        title: 'Access denied',
        description: 'You can only view confirmations for your own bookings.',
        variant: 'danger',
      })
      navigate('/bookings', { replace: true })
    }
  }, [bookingError, navigate, showToast])

  // Validation rule: only render confirmation view for CONFIRMED + SUCCESS
  useEffect(() => {
    if (booking && !isConfirmedPaid) {
      navigate(`/bookings/${booking.bookingId}`, { replace: true })
    }
  }, [booking, isConfirmedPaid, navigate])

  const fetchNotifications = useCallback(async () => {
    if (!validBookingId || !isConfirmedPaid) return
    try {
      const page = await getMyNotifications({ bookingId: parsedBookingId, page: 0, size: 10 })
      setNotifications(page.content)
    } catch {
      // Notification poll errors must never break booking confirmation UI
    }
  }, [validBookingId, isConfirmedPaid, parsedBookingId])

  useEffect(() => {
    if (!isConfirmedPaid) return
    const timer = window.setTimeout(() => {
      void fetchNotifications()
    }, 0)
    return () => window.clearTimeout(timer)
  }, [isConfirmedPaid, fetchNotifications])

  const whatsappRow =
    notifications.find((n) => n.channel === 'WHATSAPP') ?? null
  const shouldPollWa =
    Boolean(isConfirmedPaid) &&
    whatsappRow !== null &&
    isNonFinalWhatsAppStatus(whatsappRow.deliveryMode, whatsappRow.status) &&
    waPollCount < MAX_WA_POLLS

  useEffect(() => {
    if (!shouldPollWa) return
    const timer = window.setTimeout(() => {
      setWaPollCount((c) => c + 1)
      void fetchNotifications()
    }, WA_POLL_MS)
    return () => window.clearTimeout(timer)
  }, [shouldPollWa, waPollCount, fetchNotifications])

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
        title="Unable to load booking confirmation"
        error={bookingError}
        onRetry={refetch}
      />
    )
  }

  if (loading && !booking) {
    return (
      <div className="mx-auto max-w-2xl space-y-4" aria-busy="true">
        <Skeleton className="h-24 rounded-2xl" />
        <Skeleton className="h-56 rounded-2xl" />
        <Skeleton className="h-64 rounded-2xl" />
      </div>
    )
  }

  if (!booking || !isConfirmedPaid) return null

  return (
    <div className="mx-auto max-w-2xl space-y-5">
      <BookingStepper currentStep="confirmation" />
      {/* Emerald Confirmation Banner */}
      <div
        role="status"
        className="rounded-2xl border border-seat-available/40 bg-success-bg p-5 text-success"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h1 className="text-xl font-extrabold sm:text-2xl">
            Booking Confirmed! Stripe test mode, no real money is charged
          </h1>
          <Badge variant="success">CONFIRMED</Badge>
        </div>
        <p className="mt-1 text-sm">
          Booking Reference:{' '}
          <span className="font-mono font-bold">{booking.bookingReference}</span>
        </p>
      </div>

      {/* Quick Action Row */}
      <div className="no-print flex flex-wrap gap-2">
        <Link
          to={`/bookings/${booking.bookingId}/ticket`}
          className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
        >
          Open Fullscreen QR Ticket
        </Link>
        <Button variant="secondary" onClick={() => void handleSendToTelegram()} loading={tgLoading}>
          Get Ticket on Telegram
        </Button>
        <Button variant="secondary" onClick={() => window.print()}>
          Print Receipt
        </Button>
        <Link
          to="/notifications"
          className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
        >
          Notification History
        </Link>
        <Link
          to="/bookings"
          className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
        >
          My Bookings
        </Link>
        <Link
          to="/"
          className="inline-flex h-10 items-center rounded-lg px-3 text-sm font-semibold text-crimson hover:bg-surface-subtle"
        >
          Book More Movies
        </Link>
      </div>

      {/* WhatsApp Confirmation Card */}
      <WhatsAppConfirmationCard notification={whatsappRow} polling={shouldPollWa} />

      {/* Embedded Ticket Pass Preview */}
      {ticket && <DigitalTicketStub ticket={ticket} compact />}

      {/* Itemized Payment Receipt Breakdown */}
      <div className="space-y-4">
        <PriceBreakdownCard
          ticketSubtotal={booking.pricing.ticketSubtotal}
          convenienceFee={booking.pricing.convenienceFee}
          discountAmount={booking.pricing.discountAmount}
          totalPrice={booking.pricing.totalPrice}
          couponCode={booking.pricing.couponCode}
          seatCount={booking.seats.length}
        />

        {booking.payment && (
          <Card>
            <h2 className="text-base font-bold text-text-primary">Payment Receipt</h2>
            <dl className="mt-3 grid gap-3 text-xs sm:grid-cols-2">
              <div>
                <dt className="font-semibold text-text-secondary">Payment Mode</dt>
                <dd className="mt-0.5 font-bold text-text-primary">
                  {booking.payment.paymentMode} ({booking.payment.providerCode})
                </dd>
              </div>
              <div>
                <dt className="font-semibold text-text-secondary">Payment Method</dt>
                <dd className="mt-0.5 font-bold text-text-primary">
                  {booking.payment.paymentMethod}
                </dd>
              </div>
              <div>
                <dt className="font-semibold text-text-secondary">Transaction Reference</dt>
                <dd className="mt-0.5 font-mono font-bold text-text-primary">
                  {booking.payment.transactionRef}
                </dd>
              </div>
              <div>
                <dt className="font-semibold text-text-secondary">Paid At</dt>
                <dd className="mt-0.5 font-bold text-text-primary">
                  {formatUtcInstant(booking.payment.paidAt, booking.show.timezone)}
                </dd>
              </div>
            </dl>
          </Card>
        )}
      </div>
    </div>
  )
}

export default BookingConfirmationPage
