import { useCallback, useMemo, useState } from 'react'
import {
  downloadAdminReportCsv,
  getOccupancyReport,
  getShowsRevenueReport,
  listAdminCities,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Price } from '../../components/common/Price'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import { Skeleton, SkeletonText } from '../../components/ui/Skeleton'
import { Tabs } from '../../components/ui/Tabs'
import {
  AdminDataTable,
  StatusBadge,
  triggerCsvDownload,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type { ExportReportType, ShowOccupancyRowDto, ShowRevenueRowDto } from '../../types'

const MAX_RANGE_DAYS = 366
const TABLE_PAGE_SIZE = 20

function validateReportRange(from: string, to: string): string | null {
  if (!from || !to) return null
  if (from > to) {
    return 'From date must not be after To date.'
  }
  const fromMs = Date.parse(`${from}T00:00:00Z`)
  const toMs = Date.parse(`${to}T00:00:00Z`)
  if (Number.isNaN(fromMs) || Number.isNaN(toMs)) {
    return 'Invalid date range.'
  }
  const inclusiveDays = Math.floor((toMs - fromMs) / 86_400_000) + 1
  if (inclusiveDays > MAX_RANGE_DAYS) {
    return `Date range must not exceed ${MAX_RANGE_DAYS} days.`
  }
  return null
}

function ShowsRevenueBarChart({ rows }: { rows: ShowRevenueRowDto[] }) {
  const chartRows = useMemo(() => rows.slice(0, 12), [rows])
  const maxNet = useMemo(
    () => Math.max(1, ...chartRows.map((row) => Math.max(0, row.netCollected))),
    [chartRows],
  )
  const slotWidth = Math.max(48, Math.floor(680 / Math.max(1, chartRows.length)))
  const svgWidth = Math.max(320, chartRows.length * slotWidth + 32)
  const chartHeight = 160

  return (
    <div className="space-y-2">
      <div className="overflow-x-auto rounded-lg border border-border bg-canvas/50 p-3">
        <svg
          role="img"
          aria-label="Shows net revenue bar chart"
          viewBox={`0 0 ${svgWidth} ${chartHeight + 38}`}
          className="h-52 w-full min-w-[320px]"
        >
          <line
            x1={16}
            y1={chartHeight}
            x2={svgWidth - 16}
            y2={chartHeight}
            stroke="var(--color-border-strong)"
            strokeWidth={1}
          />
          {chartRows.map((row, idx) => {
            const x = 20 + idx * slotWidth
            const barWidth = Math.max(16, slotWidth - 14)
            const clampedNet = Math.max(0, row.netCollected)
            const barHeight = Math.max(4, Math.round((clampedNet / maxNet) * (chartHeight - 20)))
            const y = chartHeight - barHeight
            return (
              <g key={row.showId}>
                <title>
                  {`${row.movieTitle} (${row.theaterName}): Net ${formatInr(row.netCollected)}, Tickets ${row.ticketsSold}`}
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
                  #{row.showId}
                </text>
              </g>
            )
          })}
        </svg>
      </div>
      <p className="text-xs text-text-muted">
        Showing top {chartRows.length} show{chartRows.length === 1 ? '' : 's'} by current report order; full figures are available in the data table below.
      </p>
    </div>
  )
}

function OccupancyBarChart({ rows }: { rows: ShowOccupancyRowDto[] }) {
  const chartRows = useMemo(() => rows.slice(0, 12), [rows])
  const slotWidth = Math.max(48, Math.floor(680 / Math.max(1, chartRows.length)))
  const svgWidth = Math.max(320, chartRows.length * slotWidth + 32)
  const chartHeight = 160

  return (
    <div className="space-y-2">
      <div className="overflow-x-auto rounded-lg border border-border bg-canvas/50 p-3">
        <svg
          role="img"
          aria-label="Show occupancy percentage bar chart"
          viewBox={`0 0 ${svgWidth} ${chartHeight + 38}`}
          className="h-52 w-full min-w-[320px]"
        >
          <line
            x1={16}
            y1={chartHeight}
            x2={svgWidth - 16}
            y2={chartHeight}
            stroke="var(--color-border-strong)"
            strokeWidth={1}
          />
          {chartRows.map((row, idx) => {
            const x = 20 + idx * slotWidth
            const barWidth = Math.max(16, slotWidth - 14)
            const clampedPct = Math.max(0, Math.min(100, row.occupancyPercent))
            const barHeight = Math.max(4, Math.round((clampedPct / 100) * (chartHeight - 20)))
            const y = chartHeight - barHeight
            return (
              <g key={row.showId}>
                <title>
                  {`${row.movieTitle} (${row.theaterName}): ${row.occupancyPercent.toFixed(1)}% (${row.bookedSeats}/${row.totalSeats})`}
                </title>
                <rect
                  x={x}
                  y={16}
                  width={barWidth}
                  height={chartHeight - 16}
                  rx={4}
                  fill="var(--color-surface-subtle)"
                />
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
                  #{row.showId}
                </text>
              </g>
            )
          })}
        </svg>
      </div>
      <p className="text-xs text-text-muted">
        Showing occupancy percentage (0-100%) across {chartRows.length} show{chartRows.length === 1 ? '' : 's'}; see table below for exact seat counts.
      </p>
    </div>
  )
}

export function AdminReportsPage() {
  const { showToast } = useToast()

  const [activeTab, setActiveTab] = useState<'SHOWS_REVENUE' | 'OCCUPANCY'>('SHOWS_REVENUE')
  const [fromInput, setFromInput] = useState('')
  const [toInput, setToInput] = useState('')
  const [cityInput, setCityInput] = useState('')
  const [applied, setApplied] = useState<{ from: string; to: string; cityId?: number }>({
    from: '',
    to: '',
  })
  const [validationError, setValidationError] = useState<string | null>(null)
  const [exportType, setExportType] = useState<ExportReportType>('SHOWS_REVENUE')
  const [exporting, setExporting] = useState(false)
  const [revenuePage, setRevenuePage] = useState(0)
  const [occupancyPage, setOccupancyPage] = useState(0)

  const citiesState = useAsync(
    useCallback((signal) => listAdminCities({ page: 0, size: 200 }, signal), []),
    [],
  )

  const revenueState = useAsync(
    useCallback(
      (signal) =>
        getShowsRevenueReport(
          {
            from: applied.from || undefined,
            to: applied.to || undefined,
            cityId: applied.cityId,
          },
          signal,
        ),
      [applied.cityId, applied.from, applied.to],
    ),
    [applied.cityId, applied.from, applied.to],
  )

  const occupancyState = useAsync(
    useCallback(
      (signal) =>
        getOccupancyReport(
          {
            from: applied.from || undefined,
            to: applied.to || undefined,
            cityId: applied.cityId,
          },
          signal,
        ),
      [applied.cityId, applied.from, applied.to],
    ),
    [applied.cityId, applied.from, applied.to],
  )

  const handleApplyFilters = () => {
    const rangeErr = validateReportRange(fromInput, toInput)
    if (rangeErr) {
      setValidationError(rangeErr)
      return
    }
    setValidationError(null)
    setRevenuePage(0)
    setOccupancyPage(0)
    const parsedCity = cityInput ? Number.parseInt(cityInput, 10) : Number.NaN
    setApplied({
      from: fromInput,
      to: toInput,
      cityId: Number.isFinite(parsedCity) && parsedCity > 0 ? parsedCity : undefined,
    })
  }

  const handleResetFilters = () => {
    setFromInput('')
    setToInput('')
    setCityInput('')
    setValidationError(null)
    setRevenuePage(0)
    setOccupancyPage(0)
    setApplied({ from: '', to: '' })
  }

  const handleTabChange = (nextId: string) => {
    const nextTab = nextId === 'OCCUPANCY' ? 'OCCUPANCY' : 'SHOWS_REVENUE'
    setActiveTab(nextTab)
    setExportType(nextTab)
  }

  const handleExportCsv = async (targetType: ExportReportType = exportType) => {
    const rangeErr = validateReportRange(fromInput, toInput)
    if (rangeErr) {
      setValidationError(rangeErr)
      return
    }
    setValidationError(null)
    setExporting(true)
    try {
      const parsedCity = cityInput ? Number.parseInt(cityInput, 10) : Number.NaN
      const { blob, filename } = await downloadAdminReportCsv({
        from: fromInput || applied.from || undefined,
        to: toInput || applied.to || undefined,
        cityId: Number.isFinite(parsedCity) && parsedCity > 0 ? parsedCity : applied.cityId,
        reportType: targetType,
      })
      triggerCsvDownload(blob, filename)
      showToast({
        title: 'CSV export downloaded',
        description: filename,
        variant: 'success',
      })
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({
        title: 'CSV export failed',
        description: apiErr.detail,
        variant: 'danger',
      })
    } finally {
      setExporting(false)
    }
  }

  const revenueColumns: AdminColumn<ShowRevenueRowDto>[] = [
    {
      key: 'movie',
      header: 'Show / Movie',
      sortable: true,
      sortValue: (row) => row.movieTitle,
      cell: (row) => (
        <div className="min-w-[180px]">
          <p className="font-semibold text-text-primary">
            #{row.showId} · {row.movieTitle}
          </p>
          <p className="text-xs text-text-muted">
            {row.formatCode} · {row.languageCode}
          </p>
        </div>
      ),
    },
    {
      key: 'venue',
      header: 'Venue & Start',
      sortable: true,
      sortValue: (row) => row.startAt,
      cell: (row) => (
        <div className="text-xs">
          <p className="font-medium text-text-primary">
            {row.theaterName} ({row.cityName})
          </p>
          <p className="text-text-muted">
            {row.screenName} · {formatUtcInstant(row.startAt)}
          </p>
          <div className="mt-1">
            <StatusBadge status={row.showStatus} />
          </div>
        </div>
      ),
    },
    {
      key: 'bookings',
      header: 'Bookings / Tickets',
      sortable: true,
      sortValue: (row) => row.ticketsSold,
      cell: (row) => (
        <div className="text-xs">
          <p className="font-semibold text-text-primary">{row.ticketsSold} tickets</p>
          <p className="text-text-muted">
            {row.confirmedBookings} confirmed · {row.cancelledPaidBookings} cancelled
          </p>
        </div>
      ),
    },
    {
      key: 'gross',
      header: 'Gross / Refunds',
      sortable: true,
      sortValue: (row) => row.grossCollected,
      cell: (row) => (
        <div className="text-xs">
          <p className="font-semibold text-text-primary">
            Gross: <Price amount={row.grossCollected} />
          </p>
          <p className="text-text-muted">
            Processed refunds: <Price amount={row.processedRefunds} />
          </p>
          {(row.pendingRefunds > 0 || row.failedRefundAttempts > 0) && (
            <p className="text-warning">
              Pending: <Price amount={row.pendingRefunds} /> · Failed attempts: {row.failedRefundAttempts}
            </p>
          )}
        </div>
      ),
    },
    {
      key: 'net',
      header: 'Net Collected',
      sortable: true,
      sortValue: (row) => row.netCollected,
      cell: (row) => (
        <div className="space-y-1">
          <p className="font-semibold text-text-primary">
            <Price amount={row.netCollected} />
          </p>
          {row.aboveAverageNetRevenue && <Badge variant="success">Above average</Badge>}
        </div>
      ),
    },
  ]

  const occupancyColumns: AdminColumn<ShowOccupancyRowDto>[] = [
    {
      key: 'movie',
      header: 'Show / Movie',
      sortable: true,
      sortValue: (row) => row.movieTitle,
      cell: (row) => (
        <div className="min-w-[170px]">
          <p className="font-semibold text-text-primary">
            #{row.showId} · {row.movieTitle}
          </p>
          <StatusBadge status={row.showStatus} className="mt-1" />
        </div>
      ),
    },
    {
      key: 'venue',
      header: 'Venue & Start',
      sortable: true,
      sortValue: (row) => row.startAt,
      cell: (row) => (
        <div className="text-xs">
          <p className="font-medium text-text-primary">
            {row.theaterName} ({row.cityName})
          </p>
          <p className="text-text-muted">
            {row.screenName} · {formatUtcInstant(row.startAt)}
          </p>
        </div>
      ),
    },
    {
      key: 'seats',
      header: 'Seats Breakdown',
      sortable: true,
      sortValue: (row) => row.bookedSeats,
      cell: (row) => (
        <div className="text-xs">
          <p className="font-semibold text-text-primary">
            {row.bookedSeats} booked / {row.totalSeats} total
          </p>
          <p className="text-text-muted">
            Held: {row.heldSeats} · Available: {row.availableSeats}
          </p>
        </div>
      ),
    },
    {
      key: 'pct',
      header: 'Occupancy %',
      sortable: true,
      sortValue: (row) => row.occupancyPercent,
      cell: (row) => (
        <Badge
          variant={
            row.occupancyPercent >= 75
              ? 'success'
              : row.occupancyPercent >= 35
                ? 'info'
                : 'neutral'
          }
        >
          {row.occupancyPercent.toFixed(1)}%
        </Badge>
      ),
    },
  ]

  const showsRevenuePanel = (() => {
    if (revenueState.loading) {
      return (
        <Card className="space-y-4">
          <Skeleton className="h-44 w-full" />
          <SkeletonText lines={4} />
        </Card>
      )
    }
    if (revenueState.error) {
      return <ErrorState error={revenueState.error} onRetry={revenueState.refetch} />
    }
    const report = revenueState.data
    if (!report) return null

    const totalPages = Math.max(1, Math.ceil(report.shows.length / TABLE_PAGE_SIZE))
    const safePage = Math.min(revenuePage, totalPages - 1)
    const pagedRows = report.shows.slice(
      safePage * TABLE_PAGE_SIZE,
      (safePage + 1) * TABLE_PAGE_SIZE,
    )

    return (
      <div className="space-y-5">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Gross Collected
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">
              <Price amount={report.totalGrossCollected} />
            </p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Processed Refunds
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">
              <Price amount={report.totalProcessedRefunds} />
            </p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Net Collected
            </p>
            <p className="mt-1 text-xl font-bold text-crimson">
              <Price amount={report.totalNetCollected} />
            </p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Avg Show Net
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">
              <Price amount={report.averageShowNetRevenue} />
            </p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Bookings / Tickets
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">
              {report.totalConfirmedBookings} · {report.totalTicketsSold}
            </p>
          </Card>
        </div>

        {report.shows.length === 0 ? (
          <EmptyState
            title="No show revenue data for this filter"
            description="Adjust the date window or city filter to view shows revenue."
          />
        ) : (
          <>
            <Card className="space-y-2">
              <h2 className="text-base font-bold text-text-primary">
                Net Revenue by Show ({report.from} to {report.to})
              </h2>
              <ShowsRevenueBarChart rows={report.shows} />
            </Card>
            <AdminDataTable
              caption="Shows revenue report"
              rows={pagedRows}
              columns={revenueColumns}
              getRowKey={(row) => row.showId}
              page={safePage}
              totalPages={totalPages}
              totalElements={report.shows.length}
              onPageChange={setRevenuePage}
            />
          </>
        )}
      </div>
    )
  })()

  const occupancyPanel = (() => {
    if (occupancyState.loading) {
      return (
        <Card className="space-y-4">
          <Skeleton className="h-44 w-full" />
          <SkeletonText lines={4} />
        </Card>
      )
    }
    if (occupancyState.error) {
      return <ErrorState error={occupancyState.error} onRetry={occupancyState.refetch} />
    }
    const report = occupancyState.data
    if (!report) return null

    const totalPages = Math.max(1, Math.ceil(report.shows.length / TABLE_PAGE_SIZE))
    const safePage = Math.min(occupancyPage, totalPages - 1)
    const pagedRows = report.shows.slice(
      safePage * TABLE_PAGE_SIZE,
      (safePage + 1) * TABLE_PAGE_SIZE,
    )

    return (
      <div className="space-y-5">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-6">
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Shows
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">{report.totalShows}</p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Capacity
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">{report.totalSeatsCapacity}</p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Booked
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">{report.totalBookedSeats}</p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Held
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">{report.totalHeldSeats}</p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Available
            </p>
            <p className="mt-1 text-xl font-bold text-text-primary">{report.totalAvailableSeats}</p>
          </Card>
          <Card>
            <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
              Overall Occupancy
            </p>
            <p className="mt-1 text-xl font-bold text-crimson">
              {report.overallOccupancyPercent.toFixed(1)}%
            </p>
          </Card>
        </div>

        {report.shows.length === 0 ? (
          <EmptyState
            title="No occupancy data for this filter"
            description="Adjust the date window or city filter to view show occupancy."
          />
        ) : (
          <>
            <Card className="space-y-2">
              <h2 className="text-base font-bold text-text-primary">
                Occupancy % by Show ({report.from} to {report.to})
              </h2>
              <OccupancyBarChart rows={report.shows} />
            </Card>
            <AdminDataTable
              caption="Shows occupancy report"
              rows={pagedRows}
              columns={occupancyColumns}
              getRowKey={(row) => row.showId}
              page={safePage}
              totalPages={totalPages}
              totalElements={report.shows.length}
              onPageChange={setOccupancyPage}
            />
          </>
        )}
      </div>
    )
  })()

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">Reports &amp; Analytics</h1>
          <p className="mt-1 text-sm text-text-secondary">
            Fan-out-safe per-show revenue, occupancy breakdown, and authenticated CSV exports.
          </p>
        </div>
        <div className="flex flex-wrap items-end gap-2">
          <div className="w-48">
            <FormField label="CSV export dataset" htmlFor="reports-export-type">
              <Select
                id="reports-export-type"
                value={exportType}
                onChange={(e) => setExportType(e.target.value as ExportReportType)}
              >
                <option value="SHOWS_REVENUE">Shows Revenue CSV</option>
                <option value="OCCUPANCY">Occupancy CSV</option>
                <option value="MOVIES_REVENUE">Movies Revenue CSV</option>
              </Select>
            </FormField>
          </div>
          <Button
            variant="primary"
            loading={exporting}
            disabled={Boolean(validationError)}
            onClick={() => void handleExportCsv(exportType)}
          >
            Export CSV
          </Button>
        </div>
      </div>

      <Card className="space-y-3">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <FormField label="From date" htmlFor="reports-from-date">
            <Input
              id="reports-from-date"
              type="date"
              value={fromInput}
              onChange={(e) => {
                const next = e.target.value
                setFromInput(next)
                setValidationError(validateReportRange(next, toInput))
              }}
            />
          </FormField>
          <FormField label="To date" htmlFor="reports-to-date">
            <Input
              id="reports-to-date"
              type="date"
              value={toInput}
              onChange={(e) => {
                const next = e.target.value
                setToInput(next)
                setValidationError(validateReportRange(fromInput, next))
              }}
            />
          </FormField>
          <FormField label="City" htmlFor="reports-city-select">
            <Select
              id="reports-city-select"
              value={cityInput}
              onChange={(e) => setCityInput(e.target.value)}
            >
              <option value="">All cities</option>
              {(citiesState.data?.content ?? []).map((city) => (
                <option key={city.id} value={city.id}>
                  {city.name} ({city.state})
                </option>
              ))}
            </Select>
          </FormField>
          <div className="flex items-end gap-2">
            <Button
              variant="primary"
              onClick={handleApplyFilters}
              disabled={Boolean(validationError)}
            >
              Apply
            </Button>
            <Button variant="secondary" onClick={handleResetFilters}>
              Reset
            </Button>
          </div>
        </div>
        {validationError && (
          <div
            role="alert"
            className="rounded-lg border border-danger/30 bg-danger-bg px-3 py-2 text-xs text-danger"
          >
            <strong className="font-semibold">Invalid date range:</strong> {validationError}
          </div>
        )}
      </Card>

      <Tabs
        ariaLabel="Report datasets"
        activeId={activeTab}
        onChange={handleTabChange}
        items={[
          {
            id: 'SHOWS_REVENUE',
            label: 'Shows Revenue',
            content: showsRevenuePanel,
          },
          {
            id: 'OCCUPANCY',
            label: 'Occupancy',
            content: occupancyPanel,
          },
        ]}
      />
    </div>
  )
}

export default AdminReportsPage
