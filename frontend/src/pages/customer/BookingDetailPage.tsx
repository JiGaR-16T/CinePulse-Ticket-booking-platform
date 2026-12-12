import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { getBookingDetail } from '../../api'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { StatusPill } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { CancelBookingModal } from '../../features/booking/CancelBookingModal'
import { PriceBreakdownCard } from '../../features/booking/PriceBreakdownCard'
import { FoodOrderTracker } from '../../features/booking/FoodOrderTracker'
import { useAsync } from '../../hooks/useAsync'
import { formatShowDateAndTime, formatUtcInstant } from '../../lib/date'
import { formatInr } from '../../lib/money'
import type { BookingDetailDto } from '../../types'

export function BookingDetailPage() {
  const { bookingId } = useParams<{ bookingId: string }>()
  const parsedBookingId = Number.parseInt(bookingId ?? '', 10)
  const validBookingId = Number.isInteger(parsedBookingId) && parsedBookingId > 0

  const navigate = useNavigate()
  const { showToast } = useToast()
  const [cancelOpen, setCancelOpen] = useState(false)

  const loadDetail = useCallback(
    (signal: AbortSignal) => getBookingDetail(parsedBookingId, signal),
    [parsedBookingId],
  )

  const {
    data: detail,
    error,
    loading,
    refetch,
  } = useAsync<BookingDetailDto>(loadDetail, [parsedBookingId], {
    enabled: validBookingId,
  })

  useEffect(() => {
    if (error?.status === 403) {
      showToast({
        title: 'Access denied',
        description: 'You can only inspect your own bookings.',
        variant: 'danger',
      })
      navigate('/bookings', { replace: true })
    }
  }, [error, navigate, showToast])

  if (!validBookingId || error?.status === 404) {
    return (
      <Card className="mx-auto max-w-lg text-center">
        <h1 className="text-xl font-bold text-text-primary">Booking not found</h1>
        <p className="mt-2 text-sm text-text-secondary">
          The requested booking could not be located.
        </p>
        <div className="mt-4">
          <Link
            to="/bookings"
            className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Return to My Bookings
          </Link>
        </div>
      </Card>
    )
  }

  if (error && error.status !== 403) {
    return (
      <ErrorState
        title="Unable to load booking details"
        error={error}
        onRetry={refetch}
      />
    )
  }

  if (loading && !detail) {
    return (
      <div className="grid gap-6 lg:grid-cols-12" aria-busy="true">
        <Skeleton className="h-80 rounded-2xl lg:col-span-7" />
        <Skeleton className="h-80 rounded-2xl lg:col-span-5" />
      </div>
    )
  }

  if (!detail) return null

  const { date, time } = formatShowDateAndTime({
    localDate: detail.show.localDate,
    localTime: detail.show.localTime,
    startAtUtc: detail.show.startAtUtc,
    timezone: detail.show.timezone,
  })

  const hasTicket = Boolean(detail.ticketSummary)
  const isZeroAmountCancelled =
    detail.status === 'CANCELLED' &&
    detail.refunds.length === 0 &&
    detail.pricing.totalPrice === 0

  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="text-xs font-medium text-text-secondary">
        <Link to="/bookings" className="text-crimson hover:underline">
          My Bookings
        </Link>
        <span className="mx-1.5">›</span>
        <span>Booking #{detail.bookingReference}</span>
      </nav>

      {/* Summary Header */}
      <Card>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <h1 className="text-2xl font-extrabold text-text-primary">
                {detail.show.movieTitle}
              </h1>
              <StatusPill status={detail.status} />
            </div>
            <p className="mt-1 text-sm text-text-secondary">
              {detail.show.theaterName} · {detail.show.screenName} · {detail.show.formatCode} ·{' '}
              {detail.show.languageName}
            </p>
            <p className="mt-0.5 text-xs font-medium text-text-secondary">
              {date} · {time} · Ref:{' '}
              <span className="font-mono font-bold text-text-primary">
                {detail.bookingReference}
              </span>
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {hasTicket && (
              <Link
                to={`/bookings/${detail.bookingId}/ticket`}
                className="inline-flex h-9 items-center rounded-lg bg-crimson px-3.5 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
              >
                {detail.status === 'CANCELLED' ? 'View Voided Pass' : 'View M-Ticket'}
              </Link>
            )}
            <Button
              variant="danger"
              size="sm"
              disabled={!detail.canCancel}
              onClick={() => setCancelOpen(true)}
            >
              Cancel Booking
            </Button>
            <Link
              to="/bookings"
              className="inline-flex h-9 items-center rounded-lg border border-border-strong bg-surface px-3.5 text-xs font-semibold text-text-primary hover:bg-surface-subtle"
            >
              Back to Bookings
            </Link>
          </div>
        </div>

        {!detail.canCancel && detail.cancelDisabledReason && (
          <p className="mt-3 rounded-lg bg-surface-subtle px-3 py-2 text-xs text-text-secondary">
            Cancellation unavailable: {detail.cancelDisabledReason}
          </p>
        )}
      </Card>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Left Column: Seat Snapshots & Timeline */}
        <div className="space-y-5 lg:col-span-7">
          <Card>
            <h2 className="text-base font-bold text-text-primary">
              Seat Snapshots ({detail.seats.length})
            </h2>
            <div className="mt-3 overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead>
                  <tr className="border-b border-border text-xs text-text-secondary">
                    <th className="py-2 pr-4 font-semibold">Seat</th>
                    <th className="py-2 pr-4 font-semibold">Category</th>
                    <th className="py-2 text-right font-semibold">Price</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {detail.seats.map((seat) => (
                    <tr key={seat.seatId}>
                      <td className="py-2 pr-4 font-bold text-text-primary">
                        {seat.seatNumber}
                      </td>
                      <td className="py-2 pr-4 text-text-secondary">
                        {seat.seatCategory}
                      </td>
                      <td className="py-2 text-right font-semibold text-text-primary tabular-nums">
                        {formatInr(seat.seatPrice)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Card>

          <Card>
            <h2 className="text-base font-bold text-text-primary">
              Booking Status Timeline
            </h2>
            <ol className="mt-3 space-y-3 border-l-2 border-border pl-4">
              {detail.statusHistory.map((entry, idx) => (
                <li key={`${entry.changedAt}-${idx}`} className="text-xs">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-bold text-text-primary">
                      {entry.oldStatus ? `${entry.oldStatus} → ${entry.newStatus}` : entry.newStatus}
                    </span>
                    <span className="text-text-muted">
                      {formatUtcInstant(entry.changedAt, detail.show.timezone)}
                    </span>
                  </div>
                  {entry.reason && (
                    <p className="mt-0.5 text-text-secondary">{entry.reason}</p>
                  )}
                </li>
              ))}
            </ol>
          </Card>
        </div>

        {/* Right Column: Pricing, Payment & Refund Ledger */}
        <div className="space-y-5 lg:col-span-5">
          <PriceBreakdownCard
            ticketSubtotal={detail.pricing.ticketSubtotal}
            convenienceFee={detail.pricing.convenienceFee}
            discountAmount={detail.pricing.discountAmount}
            totalPrice={detail.pricing.totalPrice}
            couponCode={detail.pricing.couponCode}
            seatCount={detail.seats.length}
          />

          <FoodOrderTracker bookingId={detail.bookingId} />

          <Card>
            <h2 className="text-base font-bold text-text-primary">Payment Record</h2>
            {detail.payment ? (
              <dl className="mt-3 grid gap-2.5 text-xs">
                <div className="flex justify-between gap-2">
                  <dt className="text-text-secondary">Status</dt>
                  <dd>
                    <StatusPill status={detail.payment.paymentStatus} />
                  </dd>
                </div>
                <div className="flex justify-between gap-2">
                  <dt className="text-text-secondary">Transaction Ref</dt>
                  <dd className="font-mono font-bold text-text-primary">
                    {detail.payment.transactionRef}
                  </dd>
                </div>
                <div className="flex justify-between gap-2">
                  <dt className="text-text-secondary">Mode / Method</dt>
                  <dd className="font-semibold text-text-primary">
                    {detail.payment.paymentMode} ({detail.payment.paymentMethod})
                  </dd>
                </div>
                <div className="flex justify-between gap-2">
                  <dt className="text-text-secondary">Paid At</dt>
                  <dd className="font-medium text-text-primary">
                    {detail.payment.paidAt
                      ? formatUtcInstant(detail.payment.paidAt, detail.show.timezone)
                      : 'Not paid'}
                  </dd>
                </div>
              </dl>
            ) : (
              <p className="mt-2 text-xs text-text-secondary">No payment record recorded yet.</p>
            )}
          </Card>

          {(detail.refunds.length > 0 || detail.status === 'CANCELLED') && (
            <Card>
              <h2 className="text-base font-bold text-text-primary">Refund Ledger</h2>
              {isZeroAmountCancelled ? (
                <p className="mt-2 rounded-lg bg-surface-subtle px-3 py-2 text-xs font-medium text-text-secondary">
                  No refund required (zero-amount booking)
                </p>
              ) : detail.refunds.length === 0 ? (
                <p className="mt-2 text-xs text-text-secondary">
                  No refund record created (booking did not have a completed payment).
                </p>
              ) : (
                <div className="mt-3 space-y-3">
                  {detail.refunds.map((refund) => (
                    <div
                      key={refund.refundId}
                      className="rounded-xl border border-border bg-surface-subtle p-3 text-xs"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono font-bold text-text-primary">
                          {refund.refundRef}
                        </span>
                        <StatusPill status={refund.refundStatus} />
                      </div>
                      <div className="mt-2 flex items-center justify-between text-text-secondary">
                        <span>Mode: {refund.refundMode}</span>
                        <span className="font-bold text-text-primary tabular-nums">
                          {formatInr(refund.amount)}
                        </span>
                      </div>
                      {refund.reason && (
                        <p className="mt-1 text-text-secondary">Reason: {refund.reason}</p>
                      )}
                      {refund.completedAt && (
                        <p className="mt-1 text-text-muted">
                          Completed: {formatUtcInstant(refund.completedAt, detail.show.timezone)}
                        </p>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </Card>
          )}
        </div>
      </div>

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
        onCancelled={() => refetch()}
      />
    </div>
  )
}

export default BookingDetailPage
