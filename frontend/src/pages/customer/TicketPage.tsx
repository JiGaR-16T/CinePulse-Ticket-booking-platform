import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { getBookingDetail, getBookingTicket } from '../../api'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { CancelBookingModal } from '../../features/booking/CancelBookingModal'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { DigitalTicketStub } from '../../features/booking/DigitalTicketStub'
import { FoodOrderTracker } from '../../features/booking/FoodOrderTracker'
import { useAsync } from '../../hooks/useAsync'
import { formatShowDateAndTime } from '../../lib/date'
import type { BookingDetailDto, CustomerTicketResponse } from '../../types'

function downloadNonSecretPassSummary(ticket: CustomerTicketResponse): void {
  const { date, time } = formatShowDateAndTime({
    localDate: ticket.showInfo.localDate,
    localTime: ticket.showInfo.localTime,
    startAtUtc: ticket.showInfo.startAt,
    timezone: ticket.showInfo.timezone,
  })
  const lines = [
    'CinePulse Pass Information (Demo Simulation)',
    `Booking Reference: ${ticket.bookingReference}`,
    `Ticket Code: ${ticket.ticketCode}`,
    `Ticket Status: ${ticket.ticketStatus}`,
    `Delivery Mode: ${ticket.deliveryMode}`,
    `Movie: ${ticket.showInfo.movieTitle}`,
    `Venue: ${ticket.showInfo.theaterName} (${ticket.showInfo.screenName})`,
    `Showtime: ${date} ${time} (${ticket.showInfo.timezone})`,
    `Seats: ${ticket.seats.map((s) => `${s.seatNumber} [${s.seatCategory}]`).join(', ')}`,
    `Notice: ${ticket.demoNotice}`,
  ]
  const blob = new Blob([lines.join('\n')], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `${ticket.bookingReference}-pass.txt`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

export function TicketPage() {
  const { bookingId } = useParams<{ bookingId: string }>()
  const parsedBookingId = Number.parseInt(bookingId ?? '', 10)
  const validBookingId = Number.isInteger(parsedBookingId) && parsedBookingId > 0

  const navigate = useNavigate()
  const { showToast } = useToast()
  const [cancelOpen, setCancelOpen] = useState(false)

  const loadTicket = useCallback(
    (signal: AbortSignal) => getBookingTicket(parsedBookingId, signal),
    [parsedBookingId],
  )
  const loadDetail = useCallback(
    (signal: AbortSignal) =>
      getBookingDetail(parsedBookingId, signal).catch(() => null),
    [parsedBookingId],
  )

  const {
    data: ticket,
    error: ticketError,
    loading,
    refetch: refetchTicket,
  } = useAsync<CustomerTicketResponse>(loadTicket, [parsedBookingId], {
    enabled: validBookingId,
  })

  const { data: detail, refetch: refetchDetail } = useAsync<BookingDetailDto | null>(
    loadDetail,
    [parsedBookingId],
    { enabled: validBookingId },
  )

  useEffect(() => {
    if (ticketError?.status === 403) {
      showToast({
        title: 'Access denied',
        description: 'You do not own this ticket.',
        variant: 'danger',
      })
      navigate('/bookings', { replace: true })
    }
  }, [ticketError, navigate, showToast])

  if (!validBookingId || ticketError?.status === 404) {
    return (
      <Card className="mx-auto max-w-md text-center">
        <h1 className="text-xl font-bold text-text-primary">Ticket not found</h1>
        <div className="mt-4">
          <Link
            to="/bookings"
            className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Back to Bookings
          </Link>
        </div>
      </Card>
    )
  }

  if (ticketError?.status === 409) {
    return (
      <Card className="mx-auto max-w-md space-y-3 text-center">
        <h1 className="text-xl font-bold text-text-primary">No ticket issued</h1>
        <p className="text-sm text-text-secondary">
          {ticketError.detail || 'This booking does not have an issued ticket pass.'}
        </p>
        <div className="flex justify-center gap-2 pt-2">
          <Link
            to={`/bookings/${parsedBookingId}`}
            className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            View Booking Details
          </Link>
          <Link
            to="/bookings"
            className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
          >
            Back to Bookings
          </Link>
        </div>
      </Card>
    )
  }

  if (ticketError && ticketError.status !== 403) {
    return (
      <ErrorState
        title="Unable to load digital pass"
        error={ticketError}
        onRetry={refetchTicket}
      />
    )
  }

  if (loading && !ticket) {
    return (
      <div className="mx-auto max-w-sm" aria-busy="true">
        <Skeleton className="h-[28rem] w-full rounded-2xl" />
      </div>
    )
  }

  if (!ticket) return null

  const canCancel = Boolean(detail?.canCancel && ticket.ticketStatus === 'ACTIVE')

  const handleSharePass = async () => {
    const summary = `CinePulse Demo Pass · ${ticket?.showInfo.movieTitle ?? ''} · Ref: ${ticket?.bookingReference ?? ''}`
    try {
      if (navigator.share) {
        await navigator.share({ title: 'CinePulse Demo Pass', text: summary })
      } else if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(summary)
      }
      showToast({ title: 'Pass summary copied (no QR secret shared)', variant: 'success' })
    } catch {
      showToast({ title: 'Unable to share pass summary', variant: 'info' })
    }
  }

  return (
    <div className="mx-auto max-w-md space-y-4">
      <BookingStepper currentStep="ticket" />
      <h1 className="font-display text-center text-xl font-extrabold text-text-primary">
        Digital Ticket &amp; Pass
      </h1>

      <DigitalTicketStub ticket={ticket} />

      <FoodOrderTracker bookingId={parsedBookingId} />

      <div className="no-print flex flex-col gap-2">
        <div className="grid grid-cols-3 gap-2">
          <Button variant="secondary" onClick={() => window.print()}>
            Print / Save PDF
          </Button>
          <Button
            variant="secondary"
            onClick={() => downloadNonSecretPassSummary(ticket)}
          >
            Download Pass
          </Button>
          <Button variant="secondary" onClick={() => void handleSharePass()}>
            Share
          </Button>
        </div>

        {canCancel && detail && (
          <Button variant="danger" onClick={() => setCancelOpen(true)}>
            Cancel Booking
          </Button>
        )}

        <div className="grid grid-cols-2 gap-2">
          <Link
            to="/bookings"
            className="inline-flex h-10 items-center justify-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
          >
            My Bookings
          </Link>
          <Link
            to="/"
            className="inline-flex h-10 items-center justify-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Home
          </Link>
        </div>
      </div>

      {detail && (
        <CancelBookingModal
          open={cancelOpen}
          booking={{
            bookingId: detail.bookingId,
            bookingReference: detail.bookingReference,
            movieTitle: detail.show.movieTitle,
            theaterName: detail.show.theaterName,
            localDate: detail.show.localDate,
            localTime: detail.show.localTime,
            startAtUtc: detail.show.startAtUtc,
            timezone: detail.show.timezone,
            seatNumbers: detail.seats.map((s) => s.seatNumber),
            totalPrice: detail.pricing.totalPrice,
          }}
          onClose={() => setCancelOpen(false)}
          onCancelled={() => {
            refetchTicket()
            refetchDetail()
          }}
        />
      )}
    </div>
  )
}

export default TicketPage
