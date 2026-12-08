import { useCallback, useMemo, useState } from 'react'
import { getAdminDashboardStats, listAdminCities } from '../../api'
import { DemoBadge } from '../../components/common/DemoBadge'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Price } from '../../components/common/Price'
import { AppIcon } from '../../components/ui/AppIcon'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import { Skeleton, SkeletonText } from '../../components/ui/Skeleton'
import { AdminDataTable, type AdminColumn } from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatInr } from '../../lib/money'
import type { DailyTrendDto, TopMovieRevenueDto } from '../../types'

const MAX_RANGE_DAYS = 366

function validateDateRange(from: string, to: string): string | null {
  if (!from || !to) return null
  if (from > to) {
    return 'From date must not be after To date.'
  }
  const fromMs = Date.parse(`${from}T00:00:00Z`)
  const toMs = Date.parse(`${to}T00:00:00Z`)
  const inclusiveDays = Math.floor((toMs - fromMs) / 86_400_000) + 1
  if (inclusiveDays > MAX_RANGE_DAYS) {
    return `Date range must not exceed ${MAX_RANGE_DAYS} days.`
  }
  return null
}

function DailyTrendChart({ rows }: { rows: DailyTrendDto[] }) {
  const maxRevenue = useMemo(
    () => Math.max(1, ...rows.map((r) => Math.max(0, r.grossRevenue, r.revenue))),
    [rows],
  )
  const barSlotWidth = Math.max(36, Math.floor(640 / Math.max(1, rows.length)))
  const svgWidth = Math.max(320, rows.length * barSlotWidth + 32)
  const chartHeight = 160

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border border-border bg-canvas/50 p-3">
        <svg
          role="img"
          aria-label="Daily net revenue bar chart"
          viewBox={`0 0 ${svgWidth} ${chartHeight + 36}`}
          className="h-48 w-full min-w-[320px]"
        >
          <line
            x1={16}
            y1={chartHeight}
            x2={svgWidth - 16}
            y2={chartHeight}
            stroke="var(--color-border-strong)"
            strokeWidth={1}
          />
          {rows.map((point, idx) => {
            const x = 20 + idx * barSlotWidth
            const barWidth = Math.max(12, barSlotWidth - 12)
            const clampedNet = Math.max(0, point.revenue)
            const barHeight = Math.max(4, Math.round((clampedNet / maxRevenue) * (chartHeight - 18)))
            const y = chartHeight - barHeight
            return (
              <g key={point.date}>
                <title>
                  {`${point.date}: Net ${formatInr(point.revenue)} (${point.bookings} bookings)`}
                </title>
                <rect
                  x={x}
                  y={y}
                  width={barWidth}
                  height={barHeight}
                  rx={4}
                  fill="var(--color-crimson)"
                />
                <text
                  x={x + barWidth / 2}
                  y={chartHeight + 18}
                  textAnchor="middle"
                  fontSize="10"
                  fill="var(--color-text-secondary)"
                >
                  {point.date.slice(5)}
                </text>
              </g>
            )
          })}
        </svg>
      </div>

      <div className="overflow-x-auto rounded-lg border border-border">
        <table className="w-full min-w-[480px] border-collapse text-left text-xs">
          <caption className="sr-only">Daily revenue trend data table</caption>
          <thead className="border-b border-border bg-canvas/70 text-[11px] font-semibold uppercase text-text-secondary">
            <tr>
              <th scope="col" className="px-3 py-2">Date</th>
              <th scope="col" className="px-3 py-2 text-right">Confirmed Bookings</th>
              <th scope="col" className="px-3 py-2 text-right">Gross Revenue</th>
              <th scope="col" className="px-3 py-2 text-right">Refunds</th>
              <th scope="col" className="px-3 py-2 text-right">Net Revenue</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-border">
            {rows.map((row) => (
              <tr key={row.date} className="hover:bg-surface-subtle/50">
                <td className="px-3 py-2 font-medium text-text-primary">{row.date}</td>
                <td className="px-3 py-2 text-right text-text-primary">{row.bookings}</td>
                <td className="px-3 py-2 text-right text-text-primary">
                  <Price amount={row.grossRevenue} />
                </td>
                <td className="px-3 py-2 text-right text-text-secondary">
                  <Price amount={row.refundedAmount} />
                </td>
                <td className="px-3 py-2 text-right font-semibold text-text-primary">
                  <Price amount={row.revenue} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

export function AdminDashboardPage() {
  const [fromInput, setFromInput] = useState('')
  const [toInput, setToInput] = useState('')
  const [cityInput, setCityInput] = useState('')

  const [appliedFilters, setAppliedFilters] = useState<{
    from?: string
    to?: string
    cityId?: number
  }>({})
  const [rangeError, setRangeError] = useState<string | null>(null)

  const citiesState = useAsync(
    useCallback((signal) => listAdminCities({ page: 0, size: 50 }, signal), []),
    [],
  )

  const statsState = useAsync(
    useCallback(
      (signal) => getAdminDashboardStats(appliedFilters, signal),
      [appliedFilters],
    ),
    [appliedFilters],
  )

  const handleApplyFilters = () => {
    const err = validateDateRange(fromInput, toInput)
    if (err) {
      setRangeError(err)
      return
    }
    setRangeError(null)
    setAppliedFilters({
      ...(fromInput ? { from: fromInput } : {}),
      ...(toInput ? { to: toInput } : {}),
      ...(cityInput ? { cityId: Number.parseInt(cityInput, 10) } : {}),
    })
  }

  const handleResetFilters = () => {
    setFromInput('')
    setToInput('')
    setCityInput('')
    setRangeError(null)
    setAppliedFilters({})
  }

  const topMovieColumns: AdminColumn<TopMovieRevenueDto>[] = [
    {
      key: 'movie',
      header: 'Movie',
      sortable: true,
      sortValue: (row) => row.movieTitle,
      cell: (row) => <span className="font-semibold text-text-primary">{row.movieTitle}</span>,
    },
    {
      key: 'bookings',
      header: 'Bookings',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.bookingsCount,
      cell: (row) => row.bookingsCount,
    },
    {
      key: 'gross',
      header: 'Gross Revenue',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.grossRevenue,
      cell: (row) => <Price amount={row.grossRevenue} />,
    },
    {
      key: 'refunded',
      header: 'Refunds',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.refundedAmount,
      cell: (row) => <Price amount={row.refundedAmount} />,
    },
    {
      key: 'net',
      header: 'Net Revenue',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.netRevenue,
      cell: (row) => (
        <span className="font-semibold text-text-primary">
          <Price amount={row.netRevenue} />
        </span>
      ),
    },
  ]

  const stats = statsState.data

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="font-display text-2xl font-bold text-text-primary">Admin Dashboard</h1>
            <DemoBadge kind="demo" />
          </div>
          <p className="text-sm text-text-secondary">
            Real-time operational KPIs, simulated MOCK revenue, and occupancy metrics
            {stats ? ` (${stats.from} to ${stats.to})` : ''}
          </p>
        </div>
      </div>

      <Card className="p-4">
        <div className="flex flex-wrap items-end gap-3">
          <div className="w-full sm:w-44">
            <label htmlFor="dash-from" className="mb-1 block text-xs font-semibold text-text-secondary">
              From Date
            </label>
            <Input
              id="dash-from"
              type="date"
              value={fromInput}
              onChange={(e) => setFromInput(e.target.value)}
            />
          </div>
          <div className="w-full sm:w-44">
            <label htmlFor="dash-to" className="mb-1 block text-xs font-semibold text-text-secondary">
              To Date
            </label>
            <Input
              id="dash-to"
              type="date"
              value={toInput}
              onChange={(e) => setToInput(e.target.value)}
            />
          </div>
          <div className="w-full sm:w-52">
            <label htmlFor="dash-city" className="mb-1 block text-xs font-semibold text-text-secondary">
              City
            </label>
            <Select
              id="dash-city"
              value={cityInput}
              onChange={(e) => setCityInput(e.target.value)}
            >
              <option value="">All Cities</option>
              {(citiesState.data?.content ?? []).map((city) => (
                <option key={city.id} value={city.id}>
                  {city.name}, {city.state}
                </option>
              ))}
            </Select>
          </div>
          <div className="flex items-center gap-2">
            <Button variant="primary" onClick={handleApplyFilters}>
              Apply Filters
            </Button>
            <Button variant="ghost" onClick={handleResetFilters}>
              Reset
            </Button>
          </div>
        </div>
        {rangeError && (
          <p role="alert" className="mt-2 text-xs font-semibold text-danger">
            {rangeError}
          </p>
        )}
      </Card>

      {statsState.loading && !stats && (
        <div className="space-y-4" aria-busy="true">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <Card className="p-4"><Skeleton className="h-20 w-full" /></Card>
            <Card className="p-4"><Skeleton className="h-20 w-full" /></Card>
            <Card className="p-4"><Skeleton className="h-20 w-full" /></Card>
          </div>
          <Card className="p-4">
            <SkeletonText lines={5} />
          </Card>
        </div>
      )}

      {statsState.error && !stats && (
        <ErrorState error={statsState.error} onRetry={statsState.refetch} />
      )}

      {stats && (
        <>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <Card className="p-4">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Gross Revenue (MOCK)
              </p>
              <p className="mt-2 text-2xl font-extrabold text-text-primary">
                <Price amount={stats.grossRevenue} />
              </p>
              <p className="mt-1 text-xs text-text-secondary">Confirmed payment collections</p>
            </Card>

            <Card className="p-4">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Processed Refunds
              </p>
              <p className="mt-2 text-2xl font-extrabold text-danger">
                <Price amount={stats.refundedAmount} />
              </p>
              <p className="mt-1 text-xs text-text-secondary">
                {stats.cancelledBookingsCount} cancelled booking
                {stats.cancelledBookingsCount === 1 ? '' : 's'}
              </p>
            </Card>

            <Card className="p-4">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Net Revenue
              </p>
              <p className="mt-2 text-2xl font-extrabold text-success">
                <Price amount={stats.netRevenue} />
              </p>
              <p className="mt-1 text-xs text-text-secondary">Gross minus processed refunds</p>
            </Card>

            <Card className="p-4">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Confirmed Bookings
              </p>
              <p className="mt-2 text-2xl font-extrabold text-text-primary">
                {stats.bookingsCount}
              </p>
              <p className="mt-1 text-xs text-text-secondary">
                {stats.activeMovies} active movies in catalog
              </p>
            </Card>

            <Card className="p-4">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Tickets Sold
              </p>
              <p className="mt-2 text-2xl font-extrabold text-text-primary">
                {stats.ticketsSold}
              </p>
              <p className="mt-1 text-xs text-text-secondary">Confirmed seat snapshots</p>
            </Card>

            <Card className="p-4">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Average Occupancy
              </p>
              <p className="mt-2 text-2xl font-extrabold text-text-primary">
                {Number(stats.occupancyPercent ?? 0).toFixed(1)}%
              </p>
              <p className="mt-1 text-xs text-text-secondary">
                Across {stats.activeShows} active scheduled show{stats.activeShows === 1 ? '' : 's'}
              </p>
            </Card>
          </div>

          <Card className="p-4 sm:p-5">
            <div className="mb-3 flex items-center justify-between gap-2">
              <h2 className="text-base font-bold text-text-primary">Daily Revenue Trend</h2>
              <span className="text-xs text-text-secondary">
                {stats.dailyTrend.length} active day{stats.dailyTrend.length === 1 ? '' : 's'}
              </span>
            </div>

            {stats.dailyTrend.length === 0 ? (
              <EmptyState
                title="No activity in selected range"
                description="No confirmed bookings or refunds were recorded for the active filter window."
              />
            ) : (
              <DailyTrendChart rows={stats.dailyTrend} />
            )}
          </Card>

          <Card className="p-4 sm:p-5">
            <h2 className="mb-3 text-base font-bold text-text-primary">Top Movies by Revenue</h2>
            <AdminDataTable
              caption="Top movies revenue summary"
              columns={topMovieColumns}
              rows={stats.topMovies}
              getRowKey={(row) => row.movieId}
              emptyTitle="No movie revenue in selected range"
              emptyDescription="Schedule shows or widen the date range to inspect movie performance."
            />
          </Card>

          <Card className="p-4 sm:p-5">
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h2 className="text-base font-bold text-text-primary">
                  Upcoming Catalog Extensions
                </h2>
                <DemoBadge kind="demo" />
                <DemoBadge kind="coming-soon" />
              </div>
              <span className="text-xs text-text-muted">Not connected to backend</span>
            </div>
            <div className="grid gap-3 sm:grid-cols-2">
              <div className="flex items-start gap-3 rounded-xl border border-border bg-surface-subtle/60 p-3.5">
                <span className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-crimson-soft text-crimson">
                  <AppIcon name="utensils" size={16} />
                </span>
                <div>
                  <p className="text-sm font-bold text-text-primary">
                    Food &amp; Beverages Inventory
                  </p>
                  <p className="mt-0.5 text-xs text-text-secondary">
                    Manage concession combos, theatre pricing, and pre-order fulfillment (Coming
                    soon).
                  </p>
                </div>
              </div>
              <div className="flex items-start gap-3 rounded-xl border border-border bg-surface-subtle/60 p-3.5">
                <span className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-crimson-soft text-crimson">
                  <AppIcon name="partyPopper" size={16} />
                </span>
                <div>
                  <p className="text-sm font-bold text-text-primary">
                    Live Events &amp; Content
                  </p>
                  <p className="mt-0.5 text-xs text-text-secondary">
                    Schedule concerts, comedy shows, and plays alongside cinema listings (Coming
                    soon).
                  </p>
                </div>
              </div>
            </div>
          </Card>
        </>
      )}
    </div>
  )
}

export default AdminDashboardPage
