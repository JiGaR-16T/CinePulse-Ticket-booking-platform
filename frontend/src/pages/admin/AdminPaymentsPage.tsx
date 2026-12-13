import { useCallback, useState } from 'react'
import { listAdminPayments } from '../../api'
import { useToast } from '../../app/toast-context'
import { Price } from '../../components/common/Price'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminToolbar,
  StatusBadge,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import type { AdminPaymentDto, PaymentMethod, PaymentMode, PaymentStatus } from '../../types'

export function AdminPaymentsPage() {
  const { showToast } = useToast()
  const defaultPaymentMode = import.meta.env.VITE_YOUPI_ENABLED === 'true' ? '' : 'MOCK'
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: {
      paymentStatus: '',
      paymentMode: defaultPaymentMode,
      method: '',
      transactionRef: '',
      from: '',
      to: '',
    },
  })
  const [dateRangeError, setDateRangeError] = useState<string | null>(null)

  const validDateRange = !filters.from || !filters.to || filters.from <= filters.to

  const paymentsState = useAsync(
    useCallback(
      (signal) =>
        listAdminPayments(
          {
            paymentStatus: (filters.paymentStatus as PaymentStatus) || undefined,
            paymentMode: (filters.paymentMode as PaymentMode) || undefined,
            method: (filters.method as PaymentMethod) || undefined,
            transactionRef: filters.transactionRef?.trim() || undefined,
            from: validDateRange ? filters.from || undefined : undefined,
            to: validDateRange ? filters.to || undefined : undefined,
            page,
            size,
          },
          signal,
        ),
      [
        filters.from,
        filters.method,
        filters.paymentMode,
        filters.paymentStatus,
        filters.to,
        filters.transactionRef,
        page,
        size,
        validDateRange,
      ],
    ),
    [
      filters.from,
      filters.method,
      filters.paymentMode,
      filters.paymentStatus,
      filters.to,
      filters.transactionRef,
      page,
      size,
      validDateRange,
    ],
  )

  const handleCopyRef = async (ref: string) => {
    try {
      await navigator.clipboard.writeText(ref)
      showToast({ title: `Copied ${ref}`, variant: 'success', durationMs: 2500 })
    } catch {
      showToast({ title: 'Transaction Ref', description: ref, variant: 'info', durationMs: 4000 })
    }
  }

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

  const columns: AdminColumn<AdminPaymentDto>[] = [
    {
      key: 'txRef',
      header: 'Transaction Ref',
      sortable: true,
      sortValue: (row) => row.transactionRef,
      cell: (row) => (
        <div className="flex min-w-[200px] items-center gap-2">
          <span className="font-mono text-xs font-semibold text-text-primary">
            {row.transactionRef}
          </span>
          <Button
            size="sm"
            variant="ghost"
            aria-label={`Copy transaction reference ${row.transactionRef}`}
            onClick={() => void handleCopyRef(row.transactionRef)}
          >
            Copy
          </Button>
        </div>
      ),
    },
    {
      key: 'booking',
      header: 'Booking & Customer',
      cell: (row) => (
        <div className="min-w-[160px] text-xs">
          <p className="font-mono font-semibold text-text-primary">{row.bookingReference}</p>
          <p className="text-text-secondary">
            {row.userName} ({row.userEmail})
          </p>
        </div>
      ),
    },
    {
      key: 'mode',
      header: 'Method / Provider',
      cell: (row) => (
        <div className="space-y-1 text-xs">
          <div className="flex flex-wrap items-center gap-1.5">
            <Badge variant="neutral">{row.paymentMethod}</Badge>
            <Badge variant="info">{row.paymentMode}</Badge>
            <span className="font-mono text-[11px] text-text-muted">{row.providerCode}</span>
          </div>
          {(row.utr || row.settlementState) && (
            <div className="flex flex-wrap items-center gap-1.5 text-[11px] text-text-secondary">
              {row.utr && <span className="font-mono">UTR: {row.utr}</span>}
              {row.settlementState && <Badge variant="neutral">{row.settlementState}</Badge>}
            </div>
          )}
        </div>
      ),
    },
    {
      key: 'amount',
      header: 'Amount',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.amount,
      cell: (row) => (
        <span className="font-semibold">
          <Price amount={row.amount} />
        </span>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.paymentStatus,
      cell: (row) => <StatusBadge status={row.paymentStatus} />,
    },
    {
      key: 'timestamps',
      header: 'Created / Paid (UTC)',
      cell: (row) => (
        <div className="min-w-[170px] text-xs">
          <p className="text-text-secondary">
            Created: {formatUtcInstant(row.createdAt, 'UTC')}
          </p>
          <p className="text-text-primary">
            Paid: {row.paymentStatus === 'SUCCESS' || row.paymentStatus === 'NEEDS_REFUND'
              ? formatUtcInstant(row.paidAt, 'UTC')
              : '—'}
          </p>
        </div>
      ),
    },
  ]

  const hasActiveFilters = Boolean(
    filters.paymentStatus ||
      (filters.paymentMode && filters.paymentMode !== defaultPaymentMode) ||
      filters.method ||
      filters.transactionRef ||
      filters.from ||
      filters.to,
  )

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">Payment Records</h1>
          <p className="text-sm text-text-secondary">
            Read-only payment audit ledger across MOCK sandbox and YouPI PG UPI sessions
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {import.meta.env.VITE_YOUPI_ENABLED === 'true' && (
            <a
              href={import.meta.env.VITE_YOUPI_PORTAL_URL ? `${String(import.meta.env.VITE_YOUPI_PORTAL_URL).replace(/7000\/?$/, '6001')}` : 'http://localhost:6001'}
              target="_blank"
              rel="noreferrer"
              className="inline-flex h-8 items-center rounded-lg border border-crimson/40 bg-crimson-soft px-3 text-xs font-semibold text-crimson hover:bg-crimson hover:text-text-inverse"
            >
              Open YouPI Admin (Approve UPI) ↗
            </a>
          )}
          <Badge variant="info">MOCK_GATEWAY &amp; YOUPI_PG · Read-Only</Badge>
        </div>
      </div>

      <AdminToolbar
        search={filters.transactionRef ?? ''}
        onSearchChange={(val) => setFilter('transactionRef', val)}
        searchPlaceholder="Search transaction ref (SIM-TXN-…)"
        searchLabel="Transaction Reference"
        hasActiveFilters={hasActiveFilters}
        onReset={() => {
          setDateRangeError(null)
          resetFilters()
        }}
      >
        <div className="w-full sm:w-36">
          <label htmlFor="pay-mode-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Payment Mode
          </label>
          <Select
            id="pay-mode-filter"
            value={filters.paymentMode ?? ''}
            onChange={(e) => setFilter('paymentMode', e.target.value)}
          >
            <option value="">All Modes</option>
            <option value="MOCK">MOCK</option>
            <option value="YOUPI">YOUPI</option>
          </Select>
        </div>
        <div className="w-full sm:w-40">
          <label htmlFor="pay-status-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Payment Status
          </label>
          <Select
            id="pay-status-filter"
            value={filters.paymentStatus ?? ''}
            onChange={(e) => setFilter('paymentStatus', e.target.value)}
          >
            <option value="">All Statuses</option>
            <option value="SUCCESS">SUCCESS</option>
            <option value="PENDING">PENDING</option>
            <option value="FAILED">FAILED</option>
            <option value="CANCELLED">CANCELLED</option>
            <option value="TIMED_OUT">TIMED_OUT</option>
            <option value="NEEDS_REFUND">NEEDS_REFUND</option>
          </Select>
        </div>

        <div className="w-full sm:w-40">
          <label htmlFor="pay-method-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Method
          </label>
          <Select
            id="pay-method-filter"
            value={filters.method ?? ''}
            onChange={(e) => setFilter('method', e.target.value)}
          >
            <option value="">All Methods</option>
            <option value="UPI">UPI</option>
            <option value="CARD">CARD</option>
            <option value="NET_BANKING">NET_BANKING</option>
            <option value="WALLET">WALLET</option>
          </Select>
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="pay-from-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            From Date
          </label>
          <Input
            id="pay-from-filter"
            type="date"
            value={filters.from ?? ''}
            onChange={(e) => handleDateChange('from', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="pay-to-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            To Date
          </label>
          <Input
            id="pay-to-filter"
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
        caption="Read-only simulated MOCK payment transactions"
        columns={columns}
        rows={paymentsState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={paymentsState.loading}
        error={paymentsState.error}
        onRetry={paymentsState.refetch}
        page={paymentsState.data?.page ?? page}
        totalPages={paymentsState.data?.totalPages ?? 1}
        totalElements={paymentsState.data?.totalElements}
        onPageChange={setPage}
      />
    </div>
  )
}

export default AdminPaymentsPage
