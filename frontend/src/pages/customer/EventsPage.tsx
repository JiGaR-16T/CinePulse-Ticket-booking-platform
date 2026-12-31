import { useCallback, useState } from 'react'
import { Link } from 'react-router-dom'
import { bookEvent, listMyEventBookings, listPublicEvents } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useCity } from '../../app/city-context'
import { useToast } from '../../app/toast-context'
import { DemoBadge } from '../../components/common/DemoBadge'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { Tabs, type TabItem } from '../../components/ui/Tabs'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import type { EventBookingDto, EventDto } from '../../types'

const CATEGORY_TABS: TabItem[] = [
  { id: 'ALL', label: 'All Events', content: null },
  { id: 'CONCERT', label: 'Concerts', content: null },
  { id: 'COMEDY', label: 'Stand-Up Comedy', content: null },
  { id: 'THEATRE', label: 'Theatre', content: null },
  { id: 'SPORTS', label: 'Sports', content: null },
]

export function EventsPage() {
  const { status: authStatus } = useAuth()
  const { selectedCity } = useCity()
  const { showToast } = useToast()

  const [category, setCategory] = useState('ALL')
  const [bookingTarget, setBookingTarget] = useState<EventDto | null>(null)
  const [quantity, setQuantity] = useState(1)
  const [submitting, setSubmitting] = useState(false)

  const loadEvents = useCallback(
    async (signal: AbortSignal) => {
      return listPublicEvents(
        {
          cityId: selectedCity?.id,
          category: category === 'ALL' ? undefined : category,
        },
        signal,
      )
    },
    [selectedCity?.id, category],
  )

  const { data: events, error, loading, refetch } = useAsync<EventDto[]>(loadEvents, [
    selectedCity?.id,
    category,
  ])

  const loadMyBookings = useCallback(
    async (signal: AbortSignal) => {
      if (authStatus !== 'authenticated') return []
      return listMyEventBookings(signal)
    },
    [authStatus],
  )

  const { data: myBookings, refetch: refetchMyBookings } = useAsync<EventBookingDto[]>(
    loadMyBookings,
    [authStatus],
  )

  const handleConfirmBooking = async () => {
    if (!bookingTarget) return
    setSubmitting(true)
    try {
      const res = await bookEvent(bookingTarget.id, quantity)
      showToast({
        title: `Event confirmed (${res.bookingRef})`,
        description: `${res.quantity} ticket(s) reserved (Stripe test mode, no real money is charged).`,
        variant: 'success',
      })
      setBookingTarget(null)
      refetch()
      refetchMyBookings()
    } catch {
      showToast({ title: 'Could not complete event booking', variant: 'danger' })
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="font-display text-2xl font-extrabold text-text-primary">
              Events &amp; Live Entertainment{selectedCity ? ` in ${selectedCity.name}` : ''}
            </h1>
            <DemoBadge />
          </div>
          <p className="text-sm text-text-secondary">
            Concerts, stand-up comedy, theatre &amp; live screenings. Stripe test mode, no real money is charged.
          </p>
        </div>
      </div>

      <Tabs
        items={CATEGORY_TABS}
        activeId={category}
        onChange={setCategory}
        ariaLabel="Event categories"
      />

      {loading ? (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {Array.from({ length: 6 }, (_, i) => (
            <Skeleton key={i} className="h-64 rounded-2xl" />
          ))}
        </div>
      ) : error ? (
        <ErrorState title="Unable to load events" error={error} onRetry={refetch} />
      ) : !events || events.length === 0 ? (
        <EmptyState
          title="No upcoming events in this filter"
          description="Try another category or switch cities to discover live entertainment."
          action={
            category !== 'ALL' ? (
              <Button variant="secondary" onClick={() => setCategory('ALL')}>
                Show All Events
              </Button>
            ) : undefined
          }
        />
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {events.map((evt) => (
            <Card key={evt.id} className="cp-card-lift flex flex-col justify-between gap-4">
              <div className="space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <Badge variant="info">{evt.category}</Badge>
                  <span className="text-xs font-semibold text-text-muted">{evt.cityName}</span>
                </div>
                <div>
                  <h2 className="font-display text-lg font-bold text-text-primary">{evt.title}</h2>
                  {evt.artistName && (
                    <p className="text-xs font-semibold text-crimson">{evt.artistName}</p>
                  )}
                </div>
                <p className="line-clamp-2 text-xs text-text-secondary">
                  {evt.description || 'Live entertainment showcase.'}
                </p>
                <div className="space-y-1 text-xs text-text-secondary">
                  <p className="flex items-center gap-1.5">
                    <AppIcon name="mapPin" size={13} className="text-crimson" />
                    <span>{evt.venueName}</span>
                  </p>
                  <p className="flex items-center gap-1.5">
                    <AppIcon name="calendar" size={13} className="text-crimson" />
                    <span>{formatUtcInstant(evt.eventDate)}</span>
                  </p>
                </div>
              </div>

              <div className="flex items-center justify-between border-t border-border pt-3">
                <div>
                  <p className="font-display text-base font-extrabold text-text-primary">
                    ₹{Number(evt.basePrice).toFixed(2)}
                  </p>
                  <p className="text-[11px] text-text-muted">{evt.availableSeats} seats left</p>
                </div>
                {authStatus === 'authenticated' ? (
                  <Button
                    variant="gold"
                    size="sm"
                    disabled={evt.availableSeats <= 0}
                    onClick={() => {
                      setQuantity(1)
                      setBookingTarget(evt)
                    }}
                  >
                    {evt.availableSeats > 0 ? 'Book Passes' : 'Sold Out'}
                  </Button>
                ) : (
                  <Link
                    to="/login"
                    className="inline-flex h-8 items-center rounded-xl bg-crimson px-3 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
                  >
                    Sign in to Book
                  </Link>
                )}
              </div>
            </Card>
          ))}
        </div>
      )}

      {authStatus === 'authenticated' && myBookings && myBookings.length > 0 && (
        <section aria-label="My Event Bookings" className="space-y-3 pt-4">
          <h2 className="font-display text-lg font-bold text-text-primary">My Event Passes</h2>
          <div className="grid gap-3 md:grid-cols-2">
            {myBookings.map((b) => (
              <Card key={b.id} padding="sm" className="flex items-center justify-between gap-3">
                <div>
                  <p className="font-mono text-xs font-bold text-crimson">{b.bookingRef}</p>
                  <p className="font-semibold text-text-primary">{b.eventTitle}</p>
                  <p className="text-xs text-text-secondary">
                    {b.venueName} · {b.quantity} pass(es) · ₹{Number(b.totalAmount).toFixed(2)} ({b.paymentMode})
                  </p>
                </div>
                <Badge variant="success">{b.status}</Badge>
              </Card>
            ))}
          </div>
        </section>
      )}

      <Modal
        open={Boolean(bookingTarget)}
        onClose={() => setBookingTarget(null)}
        title={bookingTarget ? `Book ${bookingTarget.title}` : 'Book Event'}
      >
        {bookingTarget && (
          <div className="space-y-4">
            <div className="rounded-xl border border-border bg-surface-subtle p-3 text-xs text-text-secondary">
              <p className="font-semibold text-text-primary">{bookingTarget.venueName}</p>
              <p>{formatUtcInstant(bookingTarget.eventDate)}</p>
              <p className="mt-1 font-medium text-warning">
                DEMO / SIMULATED: No real money is charged.
              </p>
            </div>
            <div className="flex items-center justify-between">
              <label htmlFor="event-qty" className="text-sm font-semibold text-text-primary">
                Number of Passes
              </label>
              <input
                id="event-qty"
                type="number"
                min={1}
                max={Math.min(10, bookingTarget.availableSeats)}
                value={quantity}
                onChange={(e) => setQuantity(Math.max(1, Math.min(10, Number(e.target.value) || 1)))}
                className="w-20 rounded-xl border border-border bg-surface px-3 py-1.5 text-center text-sm font-bold text-text-primary"
              />
            </div>
            <div className="flex items-center justify-between border-t border-border pt-3">
              <span className="text-sm text-text-secondary">Simulated Total</span>
              <span className="font-display text-lg font-extrabold text-text-primary">
                ₹{(Number(bookingTarget.basePrice) * quantity).toFixed(2)}
              </span>
            </div>
            <div className="flex justify-end gap-2">
              <Button variant="secondary" onClick={() => setBookingTarget(null)}>
                Cancel
              </Button>
              <Button variant="gold" loading={submitting} onClick={() => void handleConfirmBooking()}>
                Confirm Mock Booking
              </Button>
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}

export default EventsPage
