import { useCallback, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { getMyBookings } from '../../api'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge, StatusPill } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Pagination } from '../../components/ui/Pagination'
import { Skeleton } from '../../components/ui/Skeleton'
import { Tabs, type TabItem } from '../../components/ui/Tabs'
import {
  CancelBookingModal,
  type CancelBookingTarget,
} from '../../features/booking/CancelBookingModal'
import { PosterImage } from '../../features/discovery/PosterImage'
import { useAsync } from '../../hooks/useAsync'
import { formatShowDateAndTime } from '../../lib/date'
import { formatSeatList } from '../../lib/format'
import { formatInr } from '../../lib/money'
import type { BookingSummaryDto, BookingTab, PageResponse } from '../../types'

const TAB_DEFS: ReadonlyArray<{ id: BookingTab; label: string; emptyCopy: string }> = [
  { id: 'UPCOMING', label: 'Upcoming', emptyCopy: 'You have no upcoming bookings' },
  { id: 'PAST', label: 'Past', emptyCopy: 'No past bookings yet' },
  {
    id: 'CANCELLED_AND_FAILED',
    label: 'Cancelled & Failed',
    emptyCopy: 'No cancelled or failed bookings yet',
  },
]

function parseTab(raw: string | null): BookingTab {
  if (raw === 'PAST' || raw === 'CANCELLED_AND_FAILED') return raw
  return 'UPCOMING'
}

export function BookingsHistoryPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const activeTab = parseTab(searchParams.get('tab'))
  const [page, setPage] = useState(0)
  const [cancelTarget, setCancelTarget] = useState<CancelBookingTarget | null>(null)

  const loadBookings = useCallback(
    (signal: AbortSignal) =>
      getMyBookings({ tab: activeTab, page, size: 10 }, signal),
    [activeTab, page],
  )

  const {
    data: bookingsPage,
    error,
    loading,
    refetch,
  } = useAsync<PageResponse<BookingSummaryDto>>(loadBookings, [activeTab, page])

  const handleTabChange = (nextId: string) => {
    const nextTab = parseTab(nextId)
    setPage(0)
    const next = new URLSearchParams(searchParams)
    if (nextTab === 'UPCOMING') next.delete('tab')
    else next.set('tab', nextTab)
    setSearchParams(next, { replace: true })
  }

  const activeDef = TAB_DEFS.find((t) => t.id === activeTab) ?? TAB_DEFS[0]

  const renderTabBody = () => {
    if (loading && !bookingsPage) {
      return (
        <div className="space-y-4" aria-busy="true">
          {Array.from({ length: 4 }).map((_, idx) => (
            <Skeleton key={idx} className="h-36 w-full rounded-xl" />
          ))}
        </div>
      )
    }

    if (error) {
      return (
        <ErrorState
          title="Unable to load bookings"
          error={error}
          onRetry={refetch}
        />
      )
    }

    const items = bookingsPage?.content ?? []
    if (items.length === 0) {
      return (
        <EmptyState
          title={activeDef.emptyCopy}
          description="Discover now-showing films and reserve seats in seconds."
          action={
            <Link
              to="/movies"
              className="inline-flex h-10 items-center rounded-lg bg-crimson px-5 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Explore Movies
            </Link>
          }
        />
      )
    }

    return (
      <div className="space-y-4">
        {items.map((item) => {
          const { date, time } = formatShowDateAndTime({
            localDate: item.localDate,
            localTime: item.localTime,
            startAtUtc: item.showStartAtUtc,
            timezone: item.timezone,
          })
          const showTicketLink = item.hasIssuedTicket && (item.status === 'CONFIRMED' || item.status === 'CANCELLED')
          const ticketLabel =
            item.status === 'CANCELLED' ? 'View Voided Pass' : 'View M-Ticket / Pass'
          const canQuickCancel =
            activeTab === 'UPCOMING' &&
            item.status === 'CONFIRMED' &&
            item.ticketStatus === 'ACTIVE'

          return (
            <Card key={item.bookingId} className="p-4 sm:p-5">
              <div className="flex flex-col gap-4 sm:flex-row">
                <div className="w-20 shrink-0">
                  <PosterImage src={item.posterUrl} title={item.movieTitle} />
                </div>

                <div className="min-w-0 flex-1 space-y-2">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div>
                      <h2 className="text-base font-bold text-text-primary">
                        {item.movieTitle}
                      </h2>
                      <p className="text-xs text-text-secondary">
                        {item.formatCode} · {item.languageName} · {item.theaterName} ({item.screenName})
                      </p>
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <StatusPill status={item.status} />
                      {item.refundStatus && (
                        <Badge variant="info">
                          REFUND {item.refundStatus.replaceAll('_', ' ')}
                        </Badge>
                      )}
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-text-secondary">
                    <span>
                      {date} · {time}
                    </span>
                    <span>
                      {item.seatCount} {item.seatCount === 1 ? 'Seat' : 'Seats'}:{' '}
                      <strong className="text-text-primary">
                        {formatSeatList(item.seatNumbers)}
                      </strong>
                    </span>
                    <span className="font-mono">{item.bookingReference}</span>
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-3">
                    <span className="text-sm font-extrabold text-text-primary tabular-nums">
                      Total: {formatInr(item.totalPrice)}
                    </span>

                    <div className="flex flex-wrap items-center gap-2">
                      {showTicketLink && (
                        <Link
                          to={`/bookings/${item.bookingId}/ticket`}
                          className="inline-flex h-8 items-center rounded-lg bg-crimson px-3 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
                        >
                          {ticketLabel}
                        </Link>
                      )}
                      {canQuickCancel && (
                        <Button
                          variant="danger"
                          size="sm"
                          onClick={() =>
                            setCancelTarget({
                              bookingId: item.bookingId,
                              bookingReference: item.bookingReference,
                              movieTitle: item.movieTitle,
                              theaterName: item.theaterName,
                              localDate: item.localDate,
                              localTime: item.localTime,
                              startAtUtc: item.showStartAtUtc,
                              timezone: item.timezone,
                              seatNumbers: item.seatNumbers,
                              totalPrice: item.totalPrice,
                            })
                          }
                        >
                          Cancel Booking
                        </Button>
                      )}
                      <Link
                        to={`/bookings/${item.bookingId}`}
                        className="inline-flex h-8 items-center rounded-lg border border-border-strong bg-surface px-3 text-xs font-semibold text-text-primary hover:bg-surface-subtle"
                      >
                        View Details &amp; Receipt
                      </Link>
                    </div>
                  </div>
                </div>
              </div>
            </Card>
          )
        })}

        {bookingsPage && bookingsPage.totalPages > 1 && (
          <Pagination
            page={bookingsPage.page}
            totalPages={bookingsPage.totalPages}
            onPageChange={setPage}
          />
        )}
      </div>
    )
  }

  const tabItems: TabItem[] = useMemo(
    () =>
      TAB_DEFS.map((def) => ({
        id: def.id,
        label: def.label,
        content: activeTab === def.id ? renderTabBody() : null,
      })),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [activeTab, bookingsPage, loading, error],
  )

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-2xl font-extrabold text-text-primary">Booking History</h1>
        <p className="text-sm text-text-secondary">
          Manage upcoming digital passes, past shows, and simulated refunds.
        </p>
      </div>

      <Tabs
        ariaLabel="Booking categories"
        items={tabItems}
        activeId={activeTab}
        onChange={handleTabChange}
      />

      <CancelBookingModal
        open={cancelTarget !== null}
        booking={cancelTarget}
        onClose={() => setCancelTarget(null)}
        onCancelled={() => refetch()}
      />
    </div>
  )
}

export default BookingsHistoryPage
