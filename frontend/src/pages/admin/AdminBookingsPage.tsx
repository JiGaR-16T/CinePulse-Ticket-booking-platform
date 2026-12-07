import { useCallback, useState } from 'react'
import {
  getBookingDetail,
  listAdminBookings,
  overrideCancelAdminBooking,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { Price } from '../../components/common/Price'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Drawer } from '../../components/ui/Drawer'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Select } from '../../components/ui/Select'
import { SkeletonText } from '../../components/ui/Skeleton'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  KeyValueList,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type {
  AdminBookingDto,
  ApiError,
  BookingStatus,
  CancelBookingResponse,
} from '../../types'

export function AdminBookingsPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { status: '', showId: '', ref: '', from: '', to: '' },
  })

  const [inspectBookingId, setInspectBookingId] = useState<number | null>(null)
  const [cancelTarget, setCancelTarget] = useState<AdminBookingDto | null>(null)
  const [cancelReason, setCancelReason] = useState('')
  const [cancelling, setCancelling] = useState(false)
  const [cancelError, setCancelError] = useState<ApiError | string | null>(null)
  const [cancelResult, setCancelResult] = useState<CancelBookingResponse | null>(null)
  const [dateRangeError, setDateRangeError] = useState<string | null>(null)

  const validDateRange = !filters.from || !filters.to || filters.from <= filters.to

  const bookingsState = useAsync(
    useCallback(
      (signal) => {
        const parsedShowId = filters.showId ? Number.parseInt(filters.showId, 10) : Number.NaN
        return listAdminBookings(
          {
            status: (filters.status as BookingStatus) || undefined,
            showId: Number.isFinite(parsedShowId) && parsedShowId > 0 ? parsedShowId : undefined,
            ref: filters.ref?.trim() || undefined,
            from: validDateRange ? filters.from || undefined : undefined,
            to: validDateRange ? filters.to || undefined : undefined,
            page,
            size,
          },
          signal,
        )
      },
      [filters.from, filters.ref, filters.showId, filters.status, filters.to, page, size, validDateRange],
    ),
    [filters.from, filters.ref, filters.showId, filters.status, filters.to, page, size, validDateRange],
  )

  const handleDateChange = (key: 'from' | 'to', val: string) => {
    const nextFrom = key === 'from' ? val : (filters.from ?? '')
    const nextTo = key === 'to' ? val : (filters.to ?? '')
    if (nextFrom && nextTo && nextFrom > nextTo) {
      setDateRangeError('From date must not be after To date.')
    } else {
      setDateRangeError(null)
    }
    setFilter(key, val)
  }

  const detailState = useAsync(
    useCallback(
      (signal) => getBookingDetail(inspectBookingId!, signal),
      [inspectBookingId],
    ),
    [inspectBookingId],
    { enabled: inspectBookingId !== null },
  )

  const handleConfirmOverrideCancel = async () => {
    if (!cancelTarget) return
    setCancelling(true)
    setCancelError(null)
    try {
      const res = await overrideCancelAdminBooking(cancelTarget.bookingId, {
        reason: cancelReason.trim() || undefined,
      })
      showToast({
        title: 'Booking override cancelled',
        description: `${cancelTarget.bookingReference} (${res.refundStatus})`,
        variant: 'success',
      })
      setCancelTarget(null)
      setCancelResult(res)
      bookingsState.refetch()
      if (inspectBookingId === res.bookingId) {
        detailState.refetch()
      }
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setCancelError(formatAdminConflictMessage(apiErr, 'booking'))
    } finally {
      setCancelling(false)
    }
  }

  const columns: AdminColumn<AdminBookingDto>[] = [
    {
      key: 'ref',
      header: 'Booking Ref',
      sortable: true,
      sortValue: (row) => row.bookingReference,
      cell: (row) => (
        <div className="min-w-[155px]">
          <p className="font-mono text-xs font-bold text-text-primary">{row.bookingReference}</p>
          <p className="text-[11px] text-text-muted">ID #{row.bookingId}</p>
        </div>
      ),
    },
    {
      key: 'customer',
      header: 'Customer',
      sortable: true,
      sortValue: (row) => row.customerEmail,
      cell: (row) => (
        <div className="min-w-[160px]">
          <p className="font-semibold text-text-primary">{row.customerName}</p>
          <p className="text-xs text-text-secondary">{row.customerEmail}</p>
        </div>
      ),
    },
    {
      key: 'show',
      header: 'Movie & Showtime (UTC)',
      cell: (row) => (
        <div className="min-w-[180px] text-xs">
          <p className="font-semibold text-text-primary">{row.movieTitle}</p>
          <p className="text-text-secondary">
            {row.theaterName} · {row.screenName} (Show #{row.showId})
          </p>
          <p className="text-text-muted">{formatUtcInstant(row.showStartAtUtc, 'UTC')}</p>
        </div>
      ),
    },
    {
      key: 'seats',
      header: 'Seats',
      cell: (row) => (
        <span className="text-xs font-medium text-text-primary">
          {row.seatCount} ({row.seatNumbers.join(', ')})
        </span>
      ),
    },
    {
      key: 'total',
      header: 'Total',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.totalPrice,
      cell: (row) => (
        <div className="text-right">
          <p className="font-semibold text-text-primary">
            <Price amount={row.totalPrice} />
          </p>
          {row.discountAmount > 0 && (
            <p className="text-[11px] text-success">
              -{formatInr(row.discountAmount)} off
            </p>
          )}
        </div>
      ),
    },
    {
      key: 'payment',
      header: 'Payment / Refund',
      cell: (row) => (
        <div className="flex flex-col gap-1">
          {row.paymentStatus ? (
            <StatusBadge status={row.paymentStatus} />
          ) : (
            <span className="text-xs text-text-muted">No payment</span>
          )}
          {row.refundStatus && <StatusBadge status={row.refundStatus} />}
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Booking Status',
      sortable: true,
      sortValue: (row) => row.status,
      cell: (row) => <StatusBadge status={row.status} />,
    },
  ]

  const hasActiveFilters = Boolean(
    filters.status || filters.showId || filters.ref || filters.from || filters.to,
  )

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">Booking Management</h1>
        <p className="text-sm text-text-secondary">
          Search customer bookings, inspect seat/payment snapshots, and execute admin override
          cancellations
        </p>
      </div>

      <AdminToolbar
        search={filters.ref ?? ''}
        onSearchChange={(val) => setFilter('ref', val)}
        searchPlaceholder="Booking reference (CP-…)"
        searchLabel="Booking Reference"
        hasActiveFilters={hasActiveFilters}
        onReset={() => {
          setDateRangeError(null)
          resetFilters()
        }}
      >
        <div className="w-full sm:w-40">
          <label htmlFor="bk-status-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Status
          </label>
          <Select
            id="bk-status-filter"
            value={filters.status ?? ''}
            onChange={(e) => setFilter('status', e.target.value)}
          >
            <option value="">All Statuses</option>
            <option value="CONFIRMED">CONFIRMED</option>
            <option value="HOLD">HOLD</option>
            <option value="CANCELLED">CANCELLED</option>
            <option value="EXPIRED">EXPIRED</option>
            <option value="FAILED">FAILED</option>
          </Select>
        </div>

        <div className="w-full sm:w-28">
          <label htmlFor="bk-show-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Show ID
          </label>
          <Input
            id="bk-show-filter"
            type="number"
            min={1}
            placeholder="Any"
            value={filters.showId ?? ''}
            onChange={(e) => setFilter('showId', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="bk-from-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            From Date
          </label>
          <Input
            id="bk-from-filter"
            type="date"
            value={filters.from ?? ''}
            onChange={(e) => handleDateChange('from', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="bk-to-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            To Date
          </label>
          <Input
            id="bk-to-filter"
            type="date"
            value={filters.to ?? ''}
            onChange={(e) => handleDateChange('to', e.target.value)}
          />
        </div>
      </AdminToolbar>

      {dateRangeError && (
        <p role="alert" className="text-xs font-semibold text-danger">
          {dateRangeError}
        </p>
      )}

      <AdminDataTable
        caption="Customer booking records"
        columns={columns}
        rows={bookingsState.data?.content ?? []}
        getRowKey={(row) => row.bookingId}
        loading={bookingsState.loading}
        error={bookingsState.error}
        onRetry={bookingsState.refetch}
        page={bookingsState.data?.page ?? page}
        totalPages={bookingsState.data?.totalPages ?? 1}
        totalElements={bookingsState.data?.totalElements}
        onPageChange={setPage}
        onRowClick={(row) => setInspectBookingId(row.bookingId)}
        renderActions={(row) => (
          <>
            <Button size="sm" variant="ghost" onClick={() => setInspectBookingId(row.bookingId)}>
              Inspect
            </Button>
            {row.status === 'CONFIRMED' && (
              <Button
                size="sm"
                variant="danger"
                onClick={() => {
                  setCancelTarget(row)
                  setCancelReason('')
                  setCancelError(null)
                }}
              >
                Override Cancel
              </Button>
            )}
          </>
        )}
      />

      <Drawer
        open={inspectBookingId !== null}
        onClose={() => setInspectBookingId(null)}
        title={
          detailState.data
            ? `Booking ${detailState.data.bookingReference}`
            : `Booking #${inspectBookingId ?? ''}`
        }
        side="right"
      >
        {detailState.loading && !detailState.data && (
          <div aria-busy="true">
            <SkeletonText lines={6} />
          </div>
        )}
        {detailState.error && (
          <ErrorState error={detailState.error} onRetry={detailState.refetch} />
        )}
        {detailState.data && (
          <div className="space-y-5">
            <KeyValueList
              columns={1}
              items={[
                { label: 'Booking ID', value: String(detailState.data.bookingId) },
                { label: 'Status', value: <StatusBadge status={detailState.data.status} /> },
                { label: 'Movie', value: detailState.data.show.movieTitle },
                {
                  label: 'Venue & Screen',
                  value: `${detailState.data.show.theaterName} — ${detailState.data.show.screenName}`,
                },
                {
                  label: `Show Start (${detailState.data.show.timezone})`,
                  value: `${detailState.data.show.localDate} ${detailState.data.show.localTime}`,
                },
                {
                  label: 'Show Start (UTC)',
                  value: formatUtcInstant(detailState.data.show.startAtUtc, 'UTC'),
                },
                { label: 'Created (UTC)', value: formatUtcInstant(detailState.data.createdAt, 'UTC') },
                {
                  label: 'Confirmed (UTC)',
                  value: formatUtcInstant(detailState.data.confirmedAt, 'UTC'),
                },
                {
                  label: 'Cancelled (UTC)',
                  value: formatUtcInstant(detailState.data.cancelledAt, 'UTC'),
                },
              ]}
            />

            <div className="space-y-2">
              <h3 className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                Seat Price Snapshots
              </h3>
              <div className="space-y-1.5 rounded-lg border border-border p-3 text-xs">
                {detailState.data.seats.map((s) => (
                  <div key={s.seatId} className="flex items-center justify-between">
                    <span className="font-semibold text-text-primary">
                      {s.seatNumber} ({s.seatCategory})
                    </span>
                    <Price amount={s.seatPrice} />
                  </div>
                ))}
                <div className="mt-2 border-t border-border pt-2">
                  <div className="flex justify-between text-text-secondary">
                    <span>Subtotal + Fee</span>
                    <span>
                      {formatInr(detailState.data.pricing.ticketSubtotal)} +{' '}
                      {formatInr(detailState.data.pricing.convenienceFee)}
                    </span>
                  </div>
                  {detailState.data.pricing.discountAmount > 0 && (
                    <div className="flex justify-between text-success">
                      <span>Discount ({detailState.data.pricing.couponCode})</span>
                      <span>-{formatInr(detailState.data.pricing.discountAmount)}</span>
                    </div>
                  )}
                  <div className="mt-1 flex justify-between font-bold text-text-primary">
                    <span>Total Paid</span>
                    <Price amount={detailState.data.pricing.totalPrice} />
                  </div>
                </div>
              </div>
            </div>

            {detailState.data.payment && (
              <div className="space-y-2">
                <h3 className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                  Payment Summary ({detailState.data.payment.paymentMode})
                </h3>
                <KeyValueList
                  columns={1}
                  items={[
                    { label: 'Ref', value: detailState.data.payment.transactionRef },
                    {
                      label: 'Method / Status',
                      value: `${detailState.data.payment.paymentMethod} — ${detailState.data.payment.paymentStatus}`,
                    },
                    { label: 'Amount', value: formatInr(detailState.data.payment.amount) },
                    {
                      label: 'Paid (UTC)',
                      value: formatUtcInstant(detailState.data.payment.paidAt, 'UTC'),
                    },
                  ]}
                />
              </div>
            )}

            {detailState.data.refunds.length > 0 && (
              <div className="space-y-2">
                <h3 className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                  Refund Ledger
                </h3>
                {detailState.data.refunds.map((ref) => (
                  <KeyValueList
                    key={ref.refundId}
                    columns={1}
                    items={[
                      { label: 'Refund Ref', value: ref.refundRef },
                      { label: 'Status / Mode', value: `${ref.refundStatus} (${ref.refundMode})` },
                      { label: 'Amount', value: formatInr(ref.amount) },
                      { label: 'Reason', value: ref.reason || '—' },
                      { label: 'Completed (UTC)', value: formatUtcInstant(ref.completedAt, 'UTC') },
                    ]}
                  />
                ))}
              </div>
            )}

            {detailState.data.ticketSummary && (
              <div className="space-y-2">
                <h3 className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                  Ticket Status
                </h3>
                <div className="flex flex-wrap items-center gap-2 text-xs">
                  <Badge variant="neutral">{detailState.data.ticketSummary.ticketCode}</Badge>
                  <StatusBadge status={detailState.data.ticketSummary.status} />
                  <Badge variant="info">{detailState.data.ticketSummary.deliveryMode}</Badge>
                </div>
              </div>
            )}

            <div className="space-y-2">
              <h3 className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                Status Timeline
              </h3>
              <ul className="space-y-2 text-xs">
                {detailState.data.statusHistory.map((h, idx) => (
                  <li key={`${h.changedAt}-${idx}`} className="rounded-lg border border-border p-2">
                    <p className="font-semibold text-text-primary">
                      {h.oldStatus ? `${h.oldStatus} → ${h.newStatus}` : h.newStatus}
                    </p>
                    <p className="text-text-muted">{formatUtcInstant(h.changedAt, 'UTC')}</p>
                    {h.reason && <p className="mt-0.5 text-text-secondary">{h.reason}</p>}
                  </li>
                ))}
              </ul>
            </div>
          </div>
        )}
      </Drawer>

      <AdminFormDialog
        open={Boolean(cancelTarget)}
        onClose={() => setCancelTarget(null)}
        onSubmit={handleConfirmOverrideCancel}
        title={
          cancelTarget
            ? `Override Cancel — ${cancelTarget.bookingReference}`
            : 'Override Cancel Booking'
        }
        submitLabel="Confirm Override Cancel"
        submitting={cancelling}
        error={cancelError}
        size="sm"
      >
        <p className="rounded-lg border border-warning/30 bg-warning-bg px-3 py-2 text-xs text-warning">
          This administrator override bypasses the customer 2-hour cutoff and venue cancellation
          flag: booked seats are released, the digital ticket is voided (blocked if ticket is USED),
          and a full MOCK refund is issued when amount &gt; ₹0.00.
        </p>

        <FormField label="Reason (optional)" htmlFor="override-cancel-reason">
          <Input
            id="override-cancel-reason"
            value={cancelReason}
            onChange={(e) => setCancelReason(e.target.value)}
            placeholder="e.g. Patron emergency / Ops adjustment"
            maxLength={200}
          />
        </FormField>
      </AdminFormDialog>

      <Modal
        open={Boolean(cancelResult)}
        onClose={() => setCancelResult(null)}
        title="Override Cancellation Completed"
        size="sm"
        footer={
          <Button variant="primary" onClick={() => setCancelResult(null)}>
            Close
          </Button>
        }
      >
        {cancelResult && (
          <KeyValueList
            columns={1}
            items={[
              { label: 'Booking Status', value: <StatusBadge status={cancelResult.status} /> },
              {
                label: 'Refund Status',
                value: <StatusBadge status={cancelResult.refundStatus} />,
              },
              {
                label: 'Refund Amount (MOCK)',
                value:
                  cancelResult.refundStatus === 'NOT_APPLICABLE_ZERO_AMOUNT'
                    ? '₹0.00 (No refund required for zero-amount booking)'
                    : formatInr(cancelResult.refundAmount),
              },
              { label: 'Refund Reference', value: cancelResult.refundRef || '—' },
              {
                label: 'Cancelled (UTC)',
                value: formatUtcInstant(cancelResult.cancelledAt, 'UTC'),
              },
            ]}
          />
        )}
      </Modal>
    </div>
  )
}

export default AdminBookingsPage
