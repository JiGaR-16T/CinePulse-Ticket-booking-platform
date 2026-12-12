import { useCallback, useEffect, useState } from 'react'
import { cancelBookingFoodOrder, getBookingFoodOrder } from '../../api'
import { useToast } from '../../app/toast-context'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { cn } from '../../lib/classNames'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type { BookingFoodOrderDto } from '../../types'

const TRACKER_STEPS = [
  { key: 'ORDER_RECEIVED', label: 'Order Received' },
  { key: 'PREPARING', label: 'Popping Fresh' },
  { key: 'OUT_FOR_DELIVERY', label: 'Out for Delivery' },
  { key: 'DELIVERED', label: 'Delivered at Interval' },
] as const

export function FoodOrderTracker({
  bookingId,
  initialOrder,
}: {
  bookingId: number
  initialOrder?: BookingFoodOrderDto | null
}) {
  const { showToast } = useToast()
  const [order, setOrder] = useState<BookingFoodOrderDto | null>(initialOrder ?? null)
  const [cancelling, setCancelling] = useState(false)

  const refresh = useCallback(async () => {
    try {
      const next = await getBookingFoodOrder(bookingId)
      setOrder(next)
    } catch {
      // Best-effort tracker poll
    }
  }, [bookingId])

  useEffect(() => {
    let cancelled = false
    getBookingFoodOrder(bookingId)
      .then((next) => {
        if (!cancelled) setOrder(next)
      })
      .catch(() => {
        // Best-effort initial load
      })
    return () => {
      cancelled = true
    }
  }, [bookingId])

  useEffect(() => {
    if (!order) return
    const active = ['ORDER_RECEIVED', 'PREPARING', 'OUT_FOR_DELIVERY'].includes(order.status)
    if (!active) return
    const id = window.setInterval(() => {
      void refresh()
    }, 10000)
    return () => window.clearInterval(id)
  }, [order, refresh])

  if (!order) return null

  const activeStepIdx = TRACKER_STEPS.findIndex((s) => s.key === order.status)
  const isCancelledOrFailed = order.status === 'CANCELLED' || order.status === 'FAILED'
  const canCancel = order.status === 'ORDER_RECEIVED' || order.status === 'PENDING_PAYMENT'

  const handleCancelFood = async () => {
    setCancelling(true)
    try {
      const updated = await cancelBookingFoodOrder(bookingId)
      setOrder(updated)
      showToast({
        title: 'Food order cancelled (DEMO refund recorded)',
        variant: 'info',
      })
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({ title: 'Unable to cancel snacks', description: apiErr.detail, variant: 'danger' })
    } finally {
      setCancelling(false)
    }
  }

  return (
    <Card className="space-y-3 border-border">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h3 className="text-sm font-bold text-text-primary">
              Snacks &amp; Interval Delivery (DEMO)
            </h3>
            <Badge variant={isCancelledOrFailed ? 'danger' : order.status === 'DELIVERED' ? 'success' : 'warning'}>
              {order.status.replace(/_/g, ' ')}
            </Badge>
          </div>
          <p className="mt-0.5 text-xs text-text-secondary">
            {order.orderType === 'INTERVAL_SEAT_DELIVERY'
              ? `Delivering to Seat ${order.deliverySeatLabel ?? 'Assigned Seat'} at Interval${
                  order.scheduledDeliveryAt ? ` (~${formatUtcInstant(order.scheduledDeliveryAt)})` : ''
                }`
              : 'Standard Cinema Counter Pickup'}
          </p>
        </div>
        <span className="text-sm font-extrabold text-text-primary">
          {formatInr(order.foodTotal)}
        </span>
      </div>

      {!isCancelledOrFailed && (
        <ol className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {TRACKER_STEPS.map((step, idx) => {
            const done = activeStepIdx >= idx
            return (
              <li
                key={step.key}
                className={cn(
                  'rounded-xl border px-2.5 py-2 text-[11px] font-semibold transition-colors',
                  done
                    ? 'border-seat-available bg-success-bg text-seat-available'
                    : 'border-border bg-surface-subtle text-text-muted',
                )}
              >
                {done ? '✓ ' : `${idx + 1}. `}
                {step.label}
              </li>
            )
          })}
        </ol>
      )}

      <ul className="space-y-1 border-t border-border pt-2 text-xs text-text-secondary">
        {order.items.map((item) => (
          <li key={item.id} className="flex justify-between">
            <span>
              {item.quantity} × {item.itemName}
            </span>
            <span className="font-semibold text-text-primary">{formatInr(item.lineTotal)}</span>
          </li>
        ))}
        {order.deliveryFee > 0 && (
          <li className="flex justify-between">
            <span>Interval Seat Delivery Fee</span>
            <span className="font-semibold text-text-primary">{formatInr(order.deliveryFee)}</span>
          </li>
        )}
      </ul>

      {canCancel && (
        <div className="flex justify-end">
          <Button variant="secondary" size="sm" loading={cancelling} onClick={handleCancelFood}>
            Cancel Food Order
          </Button>
        </div>
      )}
    </Card>
  )
}
