import { useCallback, useState } from 'react'
import { listAdminRefunds, retryAdminRefund } from '../../api'
import { useToast } from '../../app/toast-context'
import { Price } from '../../components/common/Price'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminToolbar,
  ConfirmDialog,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminRefundDto, PaymentMode, RefundStatus } from '../../types'

export function AdminRefundsPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { refundStatus: '', bookingId: '', refundRef: '', refundMode: 'MOCK' },
  })

  const [retryTarget, setRetryTarget] = useState<AdminRefundDto | null>(null)
  const [retrying, setRetrying] = useState(false)
  const [retryError, setRetryError] = useState<string | null>(null)

  const refundsState = useAsync(
    useCallback(
      (signal) => {
        const parsedBookingId = filters.bookingId
          ? Number.parseInt(filters.bookingId, 10)
          : Number.NaN
        return listAdminRefunds(
          {
            refundStatus: (filters.refundStatus as RefundStatus) || undefined,
            refundMode: (filters.refundMode as PaymentMode) || undefined,
            bookingId:
              Number.isFinite(parsedBookingId) && parsedBookingId > 0
                ? parsedBookingId
                : undefined,
            refundRef: filters.refundRef?.trim() || undefined,
            page,
            size,
          },
          signal,
        )
      },
      [filters.bookingId, filters.refundMode, filters.refundRef, filters.refundStatus, page, size],
    ),
    [filters.bookingId, filters.refundMode, filters.refundRef, filters.refundStatus, page, size],
  )

  const handleConfirmRetry = async () => {
    if (!retryTarget) return
    setRetrying(true)
    setRetryError(null)
    try {
      const updated = await retryAdminRefund(retryTarget.id)
      showToast({
        title: 'Refund retry completed',
        description: `${updated.refundRef} -> ${updated.refundStatus}`,
        variant: 'success',
      })
      setRetryTarget(null)
      refundsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setRetryError(formatAdminConflictMessage(apiErr, 'refund'))
    } finally {
      setRetrying(false)
    }
  }

  const columns: AdminColumn<AdminRefundDto>[] = [
    {
      key: 'ref',
      header: 'Refund Ref',
      sortable: true,
      sortValue: (row) => row.refundRef,
      cell: (row) => (
        <div className="min-w-[160px]">
          <p className="font-mono text-xs font-bold text-text-primary">{row.refundRef}</p>
          <p className="font-mono text-[11px] text-text-muted">
            Pay: {row.paymentTransactionRef}
          </p>
        </div>
      ),
    },
    {
      key: 'booking',
      header: 'Booking & Customer',
      cell: (row) => (
        <div className="min-w-[155px] text-xs">
          <p className="font-mono font-semibold text-text-primary">
            {row.bookingReference} (#{row.bookingId})
          </p>
          <p className="text-text-secondary">{row.customerEmail}</p>
        </div>
      ),
    },
    {
      key: 'mode',
      header: 'Mode / Policy',
      cell: (row) => (
        <div className="space-y-1 text-xs">
          <Badge variant="info">{row.refundMode}</Badge>
          <p className="text-[11px] text-text-muted">Full payment amount</p>
        </div>
      ),
    },
    {
      key: 'amount',
      header: 'Refund Amount',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.amount,
      cell: (row) => (
        <span className="font-semibold text-text-primary">
          <Price amount={row.amount} />
        </span>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.refundStatus,
      cell: (row) => <StatusBadge status={row.refundStatus} />,
    },
    {
      key: 'timestamps',
      header: 'Created / Completed (UTC)',
      cell: (row) => (
        <div className="min-w-[170px] text-xs">
          <p className="text-text-secondary">{formatUtcInstant(row.createdAt, 'UTC')}</p>
          <p className="text-text-primary">{formatUtcInstant(row.completedAt, 'UTC')}</p>
        </div>
      ),
    },
  ]

  const hasActiveFilters = Boolean(
    filters.refundStatus ||
      (filters.refundMode && filters.refundMode !== 'MOCK') ||
      filters.bookingId ||
      filters.refundRef,
  )

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">Refund Records (MOCK)</h1>
          <p className="text-sm text-text-secondary">
            Full-refund ledger (amount strictly equals captured payment.amount; retry permitted only
            on FAILED rows)
          </p>
        </div>
        <Badge variant="info">MOCK Full-Refund Policy</Badge>
      </div>

      <AdminToolbar
        search={filters.refundRef ?? ''}
        onSearchChange={(val) => setFilter('refundRef', val)}
        searchPlaceholder="Search refund ref (SIM-REF-…)"
        searchLabel="Refund Reference"
        hasActiveFilters={hasActiveFilters}
        onReset={resetFilters}
      >
        <div className="w-full sm:w-40">
          <label htmlFor="ref-status-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Refund Status
          </label>
          <Select
            id="ref-status-filter"
            value={filters.refundStatus ?? ''}
            onChange={(e) => setFilter('refundStatus', e.target.value)}
          >
            <option value="">All Statuses</option>
            <option value="PROCESSED">PROCESSED</option>
            <option value="INITIATED">INITIATED</option>
            <option value="FAILED">FAILED</option>
          </Select>
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="ref-mode-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Refund Mode
          </label>
          <Select
            id="ref-mode-filter"
            value={filters.refundMode ?? ''}
            onChange={(e) => setFilter('refundMode', e.target.value)}
          >
            <option value="">All Modes</option>
            <option value="MOCK">MOCK</option>
          </Select>
        </div>

        <div className="w-full sm:w-32">
          <label htmlFor="ref-booking-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Booking ID
          </label>
          <Input
            id="ref-booking-filter"
            type="number"
            min={1}
            placeholder="Any"
            value={filters.bookingId ?? ''}
            onChange={(e) => setFilter('bookingId', e.target.value)}
          />
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Simulated refund attempts and outcomes"
        columns={columns}
        rows={refundsState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={refundsState.loading}
        error={refundsState.error}
        onRetry={refundsState.refetch}
        page={refundsState.data?.page ?? page}
        totalPages={refundsState.data?.totalPages ?? 1}
        totalElements={refundsState.data?.totalElements}
        onPageChange={setPage}
        renderActions={(row) =>
          row.refundStatus === 'FAILED' ? (
            <Button
              size="sm"
              variant="primary"
              onClick={() => {
                setRetryTarget(row)
                setRetryError(null)
              }}
            >
              Retry
            </Button>
          ) : (
            <span className="text-xs text-text-muted">—</span>
          )
        }
      />

      <ConfirmDialog
        open={Boolean(retryTarget)}
        onClose={() => !retrying && setRetryTarget(null)}
        onConfirm={handleConfirmRetry}
        title="Retry Failed Simulated Refund?"
        description={
          retryTarget
            ? `Retry refund ${retryTarget.refundRef} for booking ${retryTarget.bookingReference}?`
            : ''
        }
        consequence="Locks payment and refund rows under global lock order (payments -> refunds), transitions FAILED -> PROCESSED if eligible, and logs ADMIN_REFUND_RETRY to audit_logs."
        confirmLabel="Retry Refund"
        variant="primary"
        loading={retrying}
        error={retryError}
      />
    </div>
  )
}

export default AdminRefundsPage
