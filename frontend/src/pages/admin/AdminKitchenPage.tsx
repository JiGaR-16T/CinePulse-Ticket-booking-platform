import { useCallback, useState } from 'react'
import {
  advanceAdminFoodOrderStatus,
  listAdminFoodOrders,
  simulateAdminFoodTick,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { DemoBadge } from '../../components/common/DemoBadge'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton } from '../../components/ui/Skeleton'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type { BookingFoodOrderDto, FoodOrderStatus } from '../../types'

const NEXT_STATUS: Record<string, { target: FoodOrderStatus; label: string }> = {
  ORDER_RECEIVED: { target: 'PREPARING', label: 'Start Preparing' },
  PREPARING: { target: 'OUT_FOR_DELIVERY', label: 'Dispatch to Seat' },
  OUT_FOR_DELIVERY: { target: 'DELIVERED', label: 'Mark Delivered' },
}

export function AdminKitchenPage() {
  const { showToast } = useToast()
  const [statusFilter, setStatusFilter] = useState<FoodOrderStatus | ''>('')
  const [busyOrderId, setBusyOrderId] = useState<number | null>(null)
  const [simulating, setSimulating] = useState(false)

  const loadOrders = useCallback(
    (signal: AbortSignal) =>
      listAdminFoodOrders(statusFilter ? { status: statusFilter } : undefined, signal),
    [statusFilter],
  )

  const { data: orders, error, loading, refetch } = useAsync<BookingFoodOrderDto[]>(
    loadOrders,
    [statusFilter],
  )

  const handleAdvance = async (order: BookingFoodOrderDto, target: FoodOrderStatus) => {
    setBusyOrderId(order.id)
    try {
      await advanceAdminFoodOrderStatus(order.id, {
        newStatus: target,
        note: `Staff updated to ${target}`,
      })
      showToast({ title: `Order #${order.id} -> ${target}`, variant: 'success' })
      refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({ title: 'Status update failed', description: apiErr.detail, variant: 'danger' })
    } finally {
      setBusyOrderId(null)
    }
  }

  const handleSimulateStep = async () => {
    setSimulating(true)
    try {
      const res = await simulateAdminFoodTick()
      showToast({
        title: `DEMO simulator advanced ${res.updatedCount} active order(s)`,
        variant: 'info',
      })
      refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({ title: 'Simulator error', description: apiErr.detail, variant: 'danger' })
    } finally {
      setSimulating(false)
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="text-2xl font-bold text-text-primary">Kitchen &amp; Interval Delivery</h1>
            <DemoBadge kind="demo" />
          </div>
          <p className="text-xs text-text-secondary">
            Manage snack preparation and seat delivery statuses for confirmed bookings.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <select
            aria-label="Filter kitchen orders by status"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value as FoodOrderStatus | '')}
            className="rounded-xl border border-border bg-surface px-3 py-2 text-xs font-semibold text-text-primary"
          >
            <option value="">All Statuses</option>
            <option value="ORDER_RECEIVED">Order Received</option>
            <option value="PREPARING">Preparing</option>
            <option value="OUT_FOR_DELIVERY">Out for Delivery</option>
            <option value="DELIVERED">Delivered</option>
            <option value="CANCELLED">Cancelled</option>
          </select>
          <Button variant="secondary" size="sm" loading={simulating} onClick={handleSimulateStep}>
            Run 1 DEMO Simulator Step
          </Button>
        </div>
      </div>

      {loading ? (
        <div className="space-y-3">
          <Skeleton className="h-28 rounded-2xl" />
          <Skeleton className="h-28 rounded-2xl" />
        </div>
      ) : error ? (
        <ErrorState title="Unable to load kitchen orders" error={error} onRetry={refetch} />
      ) : !orders || orders.length === 0 ? (
        <EmptyState
          title="No kitchen orders in this queue"
          description="Confirmed customer snack & interval delivery orders appear here."
        />
      ) : (
        <div className="space-y-3">
          {orders.map((order) => {
            const nextAction = NEXT_STATUS[order.status]
            return (
              <Card key={order.id} className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-bold text-text-primary">
                      #{order.id} · {order.bookingReference}
                    </span>
                    <Badge variant={order.orderType === 'INTERVAL_SEAT_DELIVERY' ? 'crimson' : 'neutral'}>
                      {order.orderType === 'INTERVAL_SEAT_DELIVERY'
                        ? `Seat ${order.deliverySeatLabel ?? '?'}`
                        : 'Counter Pickup'}
                    </Badge>
                    <Badge variant={order.status === 'DELIVERED' ? 'success' : 'warning'}>
                      {order.status.replace(/_/g, ' ')}
                    </Badge>
                  </div>
                  <p className="text-xs text-text-secondary">
                    {order.movieTitle} · {order.theaterName} ({order.screenName})
                    {order.scheduledDeliveryAt ? ` · Interval: ${formatUtcInstant(order.scheduledDeliveryAt)}` : ''}
                  </p>
                  <p className="text-xs font-medium text-text-primary">
                    {order.items.map((i) => `${i.quantity}× ${i.itemName}`).join(', ')} ·{' '}
                    <span className="font-extrabold">{formatInr(order.foodTotal)}</span>
                  </p>
                </div>

                <div className="flex shrink-0 items-center gap-2">
                  {nextAction && (
                    <Button
                      size="sm"
                      loading={busyOrderId === order.id}
                      onClick={() => handleAdvance(order, nextAction.target)}
                    >
                      {nextAction.label}
                    </Button>
                  )}
                </div>
              </Card>
            )
          })}
        </div>
      )}
    </div>
  )
}

export default AdminKitchenPage
