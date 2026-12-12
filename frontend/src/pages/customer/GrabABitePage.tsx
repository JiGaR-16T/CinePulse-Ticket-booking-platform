import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import {
  getBookingDetail,
  getBookingFoodOrder,
  getPublicFoodMenu,
  upsertBookingFoodOrder,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { DemoBadge } from '../../components/common/DemoBadge'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Radio } from '../../components/ui/CheckboxRadioToggle'
import { Skeleton } from '../../components/ui/Skeleton'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { HoldCountdownBanner } from '../../features/booking/HoldCountdownBanner'
import { HoldExpiredModal } from '../../features/booking/HoldExpiredModal'
import { useAsync } from '../../hooks/useAsync'
import { useServerCountdown } from '../../hooks/useServerCountdown'
import { cn } from '../../lib/classNames'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type {
  BookingDetailDto,
  FoodMenuResponse,
  FoodOrderSelectionItem,
  FoodOrderType,
} from '../../types'

const INTERVAL_DELIVERY_FEE = 25

export function GrabABitePage() {
  const { bookingId } = useParams<{ bookingId: string }>()
  const parsedBookingId = Number.parseInt(bookingId ?? '', 10)
  const validBookingId = Number.isInteger(parsedBookingId) && parsedBookingId > 0

  const navigate = useNavigate()
  const { showToast } = useToast()

  const [activeCategoryId, setActiveCategoryId] = useState<number | 'ALL'>('ALL')
  const [itemQty, setItemQty] = useState<Record<number, number>>({})
  const [comboQty, setComboQty] = useState<Record<number, number>>({})
  const [orderType, setOrderType] = useState<FoodOrderType>('PICKUP')
  const [deliverySeatId, setDeliverySeatId] = useState<number | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [forcedExpired, setForcedExpired] = useState(false)

  const loadBooking = useCallback(
    (signal: AbortSignal) => getBookingDetail(parsedBookingId, signal),
    [parsedBookingId],
  )
  const loadMenu = useCallback((signal: AbortSignal) => getPublicFoodMenu(signal), [])

  const {
    data: booking,
    error: bookingError,
    loading: bookingLoading,
    refetch: refetchBooking,
  } = useAsync<BookingDetailDto>(loadBooking, [parsedBookingId], { enabled: validBookingId })

  const {
    data: menu,
    error: menuError,
    loading: menuLoading,
    refetch: refetchMenu,
  } = useAsync<FoodMenuResponse>(loadMenu, [])

  // Pre-fill existing pending food selection if user navigates back
  useEffect(() => {
    if (!validBookingId || !booking) return
    let cancelled = false
    getBookingFoodOrder(parsedBookingId)
      .then((existing) => {
        if (cancelled) return
        if (existing) {
          setOrderType(existing.orderType)
          setDeliverySeatId(existing.deliverySeatId ?? booking.seats[0]?.seatId ?? null)
          const nextItems: Record<number, number> = {}
          const nextCombos: Record<number, number> = {}
          for (const line of existing.items) {
            if (line.foodItemId != null) nextItems[line.foodItemId] = line.quantity
            if (line.foodComboId != null) nextCombos[line.foodComboId] = line.quantity
          }
          setItemQty(nextItems)
          setComboQty(nextCombos)
        } else if (booking.seats.length > 0) {
          setDeliverySeatId((prev) => prev ?? booking.seats[0].seatId)
        }
      })
      .catch(() => {
        // Non-blocking prefill
      })
    return () => {
      cancelled = true
    }
  }, [validBookingId, parsedBookingId, booking])

  const { remainingSeconds, expired } = useServerCountdown(
    booking?.holdExpiresAt,
    booking?.serverTime,
  )

  const isExpired =
    forcedExpired ||
    booking?.status === 'EXPIRED' ||
    (booking?.status === 'HOLD' && expired)

  useEffect(() => {
    if (booking?.status === 'CONFIRMED') {
      navigate(`/bookings/${booking.bookingId}/confirmation`, { replace: true })
    }
  }, [booking, navigate])

  const foodTotals = useMemo(() => {
    if (!menu) return { count: 0, foodSubtotal: 0, deliveryFee: 0, grandFoodTotal: 0 }
    let count = 0
    let subtotal = 0
    for (const item of menu.items) {
      const q = itemQty[item.id] ?? 0
      if (q > 0) {
        count += q
        subtotal += q * item.price
      }
    }
    for (const combo of menu.combos) {
      const q = comboQty[combo.id] ?? 0
      if (q > 0) {
        count += q
        subtotal += q * combo.price
      }
    }
    const fee = count > 0 && orderType === 'INTERVAL_SEAT_DELIVERY' ? INTERVAL_DELIVERY_FEE : 0
    return {
      count,
      foodSubtotal: subtotal,
      deliveryFee: fee,
      grandFoodTotal: subtotal + fee,
    }
  }, [menu, itemQty, comboQty, orderType])

  const handleAdjustItem = (id: number, maxQty: number, delta: number) => {
    setItemQty((prev) => {
      const next = Math.max(0, Math.min(maxQty, (prev[id] ?? 0) + delta))
      if (next === 0) {
        const copy = { ...prev }
        delete copy[id]
        return copy
      }
      return { ...prev, [id]: next }
    })
  }

  const handleAdjustCombo = (id: number, maxQty: number, delta: number) => {
    setComboQty((prev) => {
      const next = Math.max(0, Math.min(maxQty, (prev[id] ?? 0) + delta))
      if (next === 0) {
        const copy = { ...prev }
        delete copy[id]
        return copy
      }
      return { ...prev, [id]: next }
    })
  }

  const buildSelections = (): FoodOrderSelectionItem[] => {
    const out: FoodOrderSelectionItem[] = []
    for (const [idStr, qty] of Object.entries(itemQty)) {
      if (qty > 0) out.push({ foodItemId: Number(idStr), quantity: qty })
    }
    for (const [idStr, qty] of Object.entries(comboQty)) {
      if (qty > 0) out.push({ foodComboId: Number(idStr), quantity: qty })
    }
    return out
  }

  const handleContinue = async (skipFood: boolean) => {
    if (!booking || isExpired) return
    setSubmitting(true)
    try {
      const selections = skipFood ? [] : buildSelections()
      await upsertBookingFoodOrder(booking.bookingId, {
        orderType: selections.length > 0 ? orderType : 'PICKUP',
        deliverySeatId:
          selections.length > 0 && orderType === 'INTERVAL_SEAT_DELIVERY'
            ? deliverySeatId
            : null,
        items: selections,
      })
      navigate(`/checkout/${booking.bookingId}`)
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.code === 'HOLD_EXPIRED') {
        setForcedExpired(true)
      } else {
        showToast({
          title: 'Could not save snacks selection',
          description: apiErr.detail,
          variant: 'danger',
        })
      }
    } finally {
      setSubmitting(false)
    }
  }

  if (!validBookingId) {
    return (
      <Card className="mx-auto max-w-lg text-center">
        <h1 className="text-xl font-bold text-text-primary">Invalid booking ID</h1>
      </Card>
    )
  }

  if (bookingLoading || menuLoading) {
    return (
      <div className="mx-auto max-w-5xl space-y-5" aria-busy="true">
        <Skeleton className="h-14 rounded-2xl" />
        <Skeleton className="h-80 rounded-2xl" />
      </div>
    )
  }

  if (bookingError || !booking) {
    return <ErrorState title="Unable to load booking" error={bookingError} onRetry={refetchBooking} />
  }

  if (menuError || !menu) {
    return <ErrorState title="Unable to load snacks menu" error={menuError} onRetry={refetchMenu} />
  }

  const ticketTotal = booking.pricing.totalPrice
  const combinedPreviewTotal = ticketTotal + foodTotals.grandFoodTotal

  const filteredItems = menu.items.filter(
    (i) => activeCategoryId === 'ALL' || i.categoryId === activeCategoryId,
  )
  const filteredCombos = menu.combos.filter(
    (c) => activeCategoryId === 'ALL' || c.categoryId === activeCategoryId,
  )

  return (
    <div className="mx-auto max-w-5xl space-y-5 pb-28 md:pb-8">
      <BookingStepper currentStep="food" />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="text-2xl font-bold text-text-primary">Grab a Bite</h1>
            <DemoBadge kind="demo" />
          </div>
          <p className="text-xs text-text-secondary">
            Pre-order popcorn, snacks, or combos — or skip straight to checkout.
          </p>
        </div>
        <Button
          variant="secondary"
          disabled={isExpired || submitting}
          onClick={() => handleContinue(true)}
        >
          Skip Snacks ›
        </Button>
      </div>

      {booking.status === 'HOLD' && (
        <HoldCountdownBanner remainingSeconds={remainingSeconds} expired={isExpired} />
      )}

      {/* Category Filter Tabs */}
      <div className="flex flex-wrap gap-2" role="tablist" aria-label="Food categories">
        <button
          type="button"
          role="tab"
          aria-selected={activeCategoryId === 'ALL'}
          onClick={() => setActiveCategoryId('ALL')}
          className={cn(
            'rounded-full px-3.5 py-1.5 text-xs font-semibold transition-colors',
            activeCategoryId === 'ALL'
              ? 'bg-crimson text-white'
              : 'border border-border bg-surface text-text-secondary hover:text-text-primary',
          )}
        >
          All
        </button>
        {menu.categories.map((cat) => (
          <button
            key={cat.id}
            type="button"
            role="tab"
            aria-selected={activeCategoryId === cat.id}
            onClick={() => setActiveCategoryId(cat.id)}
            className={cn(
              'rounded-full px-3.5 py-1.5 text-xs font-semibold transition-colors',
              activeCategoryId === cat.id
                ? 'bg-crimson text-white'
                : 'border border-border bg-surface text-text-secondary hover:text-text-primary',
            )}
          >
            {cat.name}
          </button>
        ))}
      </div>

      {/* Delivery Mode Option */}
      {foodTotals.count > 0 && (
        <Card className="space-y-3">
          <h2 className="text-sm font-bold text-text-primary">Snack Delivery Option (DEMO)</h2>
          <div className="grid gap-3 sm:grid-cols-2">
            <div className="rounded-xl border border-border p-3">
              <Radio
                name="food-delivery-type"
                label="Standard Counter Pickup (Skip-the-Queue)"
                checked={orderType === 'PICKUP'}
                onChange={() => setOrderType('PICKUP')}
              />
              <p className="mt-1 pl-6 text-xs text-text-secondary">
                Collect before showtime at the express counter · Free
              </p>
            </div>
            <div className="rounded-xl border border-border p-3">
              <Radio
                name="food-delivery-type"
                label={`Deliver to my seat at Interval (+${formatInr(INTERVAL_DELIVERY_FEE)})`}
                checked={orderType === 'INTERVAL_SEAT_DELIVERY'}
                onChange={() => setOrderType('INTERVAL_SEAT_DELIVERY')}
              />
              <p className="mt-1 pl-6 text-xs text-text-secondary">
                Track live kitchen progress on your M-Ticket
              </p>
            </div>
          </div>

          {orderType === 'INTERVAL_SEAT_DELIVERY' && booking.seats.length > 0 && (
            <div className="flex flex-wrap items-center gap-2 pt-1">
              <span className="text-xs font-semibold text-text-secondary">Delivery Seat:</span>
              {booking.seats.map((seat) => (
                <button
                  key={seat.seatId}
                  type="button"
                  onClick={() => setDeliverySeatId(seat.seatId)}
                  className={cn(
                    'rounded-lg border px-2.5 py-1 text-xs font-bold transition-colors',
                    deliverySeatId === seat.seatId
                      ? 'border-crimson bg-crimson text-white'
                      : 'border-border bg-surface text-text-primary hover:border-border-strong',
                  )}
                >
                  {seat.seatNumber} ({seat.seatCategory})
                </button>
              ))}
            </div>
          )}
        </Card>
      )}

      {filteredCombos.length === 0 && filteredItems.length === 0 ? (
        <EmptyState
          title="No snacks in this category"
          description="Try another category or click Skip Snacks to proceed to checkout."
        />
      ) : (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {filteredCombos.map((combo) => {
            const qty = comboQty[combo.id] ?? 0
            return (
              <Card key={`combo-${combo.id}`} className="flex flex-col justify-between gap-3 p-3.5">
                <div className="flex gap-3">
                  <div className="h-20 w-20 shrink-0 overflow-hidden rounded-xl bg-surface-subtle">
                    {combo.imageUrl && (
                      <img
                        src={combo.imageUrl}
                        alt={combo.name}
                        loading="lazy"
                        className="h-full w-full object-cover"
                      />
                    )}
                  </div>
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex items-center gap-1.5">
                      <span
                        aria-label={combo.veg ? 'Vegetarian' : 'Non-vegetarian'}
                        className={cn(
                          'inline-block h-2.5 w-2.5 rounded-xs border',
                          combo.veg ? 'border-green-600 bg-green-600' : 'border-red-600 bg-red-600',
                        )}
                      />
                      <Badge variant="crimson">Combo</Badge>
                    </div>
                    <h3 className="text-sm font-bold text-text-primary">{combo.name}</h3>
                    {combo.description && (
                      <p className="line-clamp-2 text-xs text-text-secondary">{combo.description}</p>
                    )}
                  </div>
                </div>
                <div className="flex items-center justify-between border-t border-border/70 pt-2.5">
                  <span className="text-sm font-extrabold text-text-primary">
                    {formatInr(combo.price)}
                  </span>
                  {!combo.available ? (
                    <Badge variant="neutral">Sold Out</Badge>
                  ) : qty === 0 ? (
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={() => handleAdjustCombo(combo.id, combo.maxQtyPerOrder, 1)}
                    >
                      + Add
                    </Button>
                  ) : (
                    <div className="inline-flex items-center gap-2 rounded-lg bg-crimson px-2.5 py-1 text-xs font-bold text-white">
                      <button
                        type="button"
                        aria-label={`Remove ${combo.name}`}
                        onClick={() => handleAdjustCombo(combo.id, combo.maxQtyPerOrder, -1)}
                      >
                        −
                      </button>
                      <span>{qty}</span>
                      <button
                        type="button"
                        aria-label={`Add ${combo.name}`}
                        onClick={() => handleAdjustCombo(combo.id, combo.maxQtyPerOrder, 1)}
                      >
                        +
                      </button>
                    </div>
                  )}
                </div>
              </Card>
            )
          })}

          {filteredItems.map((item) => {
            const qty = itemQty[item.id] ?? 0
            return (
              <Card key={`item-${item.id}`} className="flex flex-col justify-between gap-3 p-3.5">
                <div className="flex gap-3">
                  <div className="h-20 w-20 shrink-0 overflow-hidden rounded-xl bg-surface-subtle">
                    {item.imageUrl && (
                      <img
                        src={item.imageUrl}
                        alt={item.name}
                        loading="lazy"
                        className="h-full w-full object-cover"
                      />
                    )}
                  </div>
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex items-center gap-1.5">
                      <span
                        aria-label={item.veg ? 'Vegetarian' : 'Non-vegetarian'}
                        className={cn(
                          'inline-block h-2.5 w-2.5 rounded-xs border',
                          item.veg ? 'border-green-600 bg-green-600' : 'border-red-600 bg-red-600',
                        )}
                      />
                      <span className="text-[11px] font-semibold text-text-secondary">
                        {item.portionLabel ?? item.categoryName}
                      </span>
                    </div>
                    <h3 className="text-sm font-bold text-text-primary">{item.name}</h3>
                    {item.description && (
                      <p className="line-clamp-2 text-xs text-text-secondary">{item.description}</p>
                    )}
                  </div>
                </div>
                <div className="flex items-center justify-between border-t border-border/70 pt-2.5">
                  <span className="text-sm font-extrabold text-text-primary">
                    {formatInr(item.price)}
                  </span>
                  {!item.available ? (
                    <Badge variant="neutral">Sold Out</Badge>
                  ) : qty === 0 ? (
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={() => handleAdjustItem(item.id, item.maxQtyPerOrder, 1)}
                    >
                      + Add
                    </Button>
                  ) : (
                    <div className="inline-flex items-center gap-2 rounded-lg bg-crimson px-2.5 py-1 text-xs font-bold text-white">
                      <button
                        type="button"
                        aria-label={`Remove ${item.name}`}
                        onClick={() => handleAdjustItem(item.id, item.maxQtyPerOrder, -1)}
                      >
                        −
                      </button>
                      <span>{qty}</span>
                      <button
                        type="button"
                        aria-label={`Add ${item.name}`}
                        onClick={() => handleAdjustItem(item.id, item.maxQtyPerOrder, 1)}
                      >
                        +
                      </button>
                    </div>
                  )}
                </div>
              </Card>
            )
          })}
        </div>
      )}

      {/* Sticky Mini-Cart Summary */}
      <div className="sticky bottom-3 z-20 rounded-2xl border border-border bg-surface p-4 shadow-lg">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="space-y-0.5 text-xs">
            <p className="font-bold text-text-primary">
              Tickets: {formatInr(ticketTotal)} + Snacks: {formatInr(foodTotals.grandFoodTotal)} ={' '}
              <span className="text-crimson">{formatInr(combinedPreviewTotal)}</span>
            </p>
            <p className="text-text-secondary">
              {foodTotals.count === 0
                ? 'No snacks selected yet (backend recalculates final totals)'
                : `${foodTotals.count} snack item(s) · ${
                    orderType === 'INTERVAL_SEAT_DELIVERY' ? 'Interval Seat Delivery' : 'Counter Pickup'
                  }`}
            </p>
          </div>
          <div className="flex items-center gap-2">
            <Button
              variant="secondary"
              disabled={isExpired || submitting}
              onClick={() => handleContinue(true)}
            >
              Skip
            </Button>
            <Button
              loading={submitting}
              disabled={isExpired}
              onClick={() => handleContinue(false)}
            >
              Continue to Checkout
            </Button>
          </div>
        </div>
      </div>

      <HoldExpiredModal
        open={isExpired}
        showId={booking.show.showId}
        onChooseSeatsAgain={() => navigate(`/shows/${booking.show.showId}/seats`, { replace: true })}
      />
    </div>
  )
}

export default GrabABitePage
