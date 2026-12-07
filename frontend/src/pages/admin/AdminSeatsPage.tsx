import { useCallback, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import {
  bulkGenerateAdminSeats,
  createAdminSeatCategory,
  listAdminScreens,
  listAdminScreenSeats,
  listAdminSeatCategories,
  toggleAdminSeat,
  updateAdminSeatCategory,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import { SkeletonText } from '../../components/ui/Skeleton'
import {
  AdminDataTable,
  AdminFormDialog,
  ConfirmDialog,
  formatAdminConflictMessage,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { ApiError, SeatCategoryDto, SeatDto } from '../../types'

const ROW_LABEL_REGEX = /^[A-Za-z0-9]{1,8}$/
const MAX_BULK_SEATS = 100

export function AdminSeatsPage() {
  const { showToast } = useToast()
  const [searchParams, setSearchParams] = useSearchParams()
  const initialScreenId = searchParams.get('screenId') ?? ''

  const [selectedScreenId, setSelectedScreenId] = useState(initialScreenId)

  // Category CRUD dialog state
  const [catOpen, setCatOpen] = useState(false)
  const [editingCat, setEditingCat] = useState<SeatCategoryDto | null>(null)
  const [catName, setCatName] = useState('')
  const [catMult, setCatMult] = useState('1.00')
  const [catOrder, setCatOrder] = useState('1')
  const [catSubmitting, setCatSubmitting] = useState(false)
  const [catServerError, setCatServerError] = useState<ApiError | null>(null)
  const [catClientErrors, setCatClientErrors] = useState<Record<string, string>>({})

  // Bulk seat create state
  const [rowLabel, setRowLabel] = useState('A')
  const [colFrom, setColFrom] = useState('1')
  const [colTo, setColTo] = useState('10')
  const [bulkCategoryId, setBulkCategoryId] = useState('')
  const [bulkSubmitting, setBulkSubmitting] = useState(false)
  const [bulkError, setBulkError] = useState<string | null>(null)

  // Seat toggle confirmation state
  const [toggleTarget, setToggleTarget] = useState<SeatDto | null>(null)
  const [toggleSubmitting, setToggleSubmitting] = useState(false)
  const [toggleError, setToggleError] = useState<string | null>(null)

  const categoriesState = useAsync(
    useCallback((signal) => listAdminSeatCategories(signal), []),
    [],
  )
  const screensState = useAsync(
    useCallback((signal) => listAdminScreens({ page: 0, size: 50 }, signal), []),
    [],
  )

  const effectiveScreenId = useMemo(() => {
    if (selectedScreenId) return Number.parseInt(selectedScreenId, 10)
    const first = screensState.data?.content?.[0]?.id
    return first ?? 0
  }, [screensState.data?.content, selectedScreenId])

  const effectiveCategoryId = useMemo(() => {
    if (bulkCategoryId) return bulkCategoryId
    const first = categoriesState.data?.[0]?.id
    return first ? String(first) : ''
  }, [bulkCategoryId, categoriesState.data])

  const seatsState = useAsync(
    useCallback(
      (signal) => listAdminScreenSeats(effectiveScreenId, signal),
      [effectiveScreenId],
    ),
    [effectiveScreenId],
    { enabled: effectiveScreenId > 0 },
  )

  const handleScreenChange = (val: string) => {
    setSelectedScreenId(val)
    setBulkError(null)
    setSearchParams(
      (prev) => {
        const next = new URLSearchParams(prev)
        if (val) next.set('screenId', val)
        else next.delete('screenId')
        return next
      },
      { replace: true },
    )
  }

  // Category handlers
  const openCreateCat = () => {
    setEditingCat(null)
    setCatName('')
    setCatMult('1.00')
    setCatOrder(String((categoriesState.data?.length ?? 0) + 1))
    setCatServerError(null)
    setCatClientErrors({})
    setCatOpen(true)
  }

  const openEditCat = (cat: SeatCategoryDto) => {
    setEditingCat(cat)
    setCatName(cat.name)
    setCatMult(String(cat.defaultMultiplier))
    setCatOrder(String(cat.displayOrder))
    setCatServerError(null)
    setCatClientErrors({})
    setCatOpen(true)
  }

  const mergedCatErrors = {
    ...(catServerError ? fieldErrors(catServerError) : {}),
    ...catClientErrors,
  }

  const handleSubmitCategory = async () => {
    const errors: Record<string, string> = {}
    const cleanName = catName.trim().toUpperCase()
    const parsedMult = Number(catMult)
    const parsedOrder = Number.parseInt(catOrder, 10)

    if (!cleanName) errors.name = 'Category name is required'
    else if (cleanName.length > 32) errors.name = 'Category name must not exceed 32 characters'
    if (!Number.isFinite(parsedMult) || parsedMult < 0.01 || parsedMult > 99.99) {
      errors.defaultMultiplier = 'Multiplier must be between 0.01 and 99.99'
    }
    if (!Number.isFinite(parsedOrder) || parsedOrder < 1) {
      errors.displayOrder = 'Display order must be at least 1'
    }

    if (Object.keys(errors).length > 0) {
      setCatClientErrors(errors)
      return
    }

    setCatClientErrors({})
    setCatServerError(null)
    setCatSubmitting(true)
    try {
      const payload = {
        name: cleanName,
        defaultMultiplier: Math.round(parsedMult * 100) / 100,
        displayOrder: parsedOrder,
      }
      if (editingCat) {
        const updated = await updateAdminSeatCategory(editingCat.id, payload)
        showToast({ title: 'Seat category updated', description: updated.name, variant: 'success' })
      } else {
        const created = await createAdminSeatCategory(payload)
        showToast({ title: 'Seat category created', description: created.name, variant: 'success' })
      }
      setCatOpen(false)
      categoriesState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setCatServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'seat category') }
          : apiErr,
      )
    } finally {
      setCatSubmitting(false)
    }
  }

  // Bulk preview
  const bulkValidation = useMemo(() => {
    const cleanRow = rowLabel.trim().toUpperCase()
    const fromNum = Number.parseInt(colFrom, 10)
    const toNum = Number.parseInt(colTo, 10)
    const catId = Number.parseInt(effectiveCategoryId, 10)

    if (!ROW_LABEL_REGEX.test(cleanRow)) {
      return { valid: false, error: 'Row label must be 1–8 alphanumeric characters', preview: [] as string[] }
    }
    if (!Number.isFinite(fromNum) || fromNum < 1 || !Number.isFinite(toNum) || toNum < 1) {
      return { valid: false, error: 'Column bounds must be >= 1', preview: [] as string[] }
    }
    if (fromNum > toNum) {
      return { valid: false, error: 'Column From must be <= Column To', preview: [] as string[] }
    }
    const count = toNum - fromNum + 1
    if (count > MAX_BULK_SEATS) {
      return {
        valid: false,
        error: `Cannot create more than ${MAX_BULK_SEATS} seats in one request (selected ${count})`,
        preview: [] as string[],
      }
    }
    if (!Number.isFinite(catId) || catId <= 0) {
      return { valid: false, error: 'Select a seat category', preview: [] as string[] }
    }
    const preview: string[] = []
    for (let col = fromNum; col <= toNum; col += 1) {
      preview.push(`${cleanRow}${col}`)
    }
    return { valid: true, error: null, preview, cleanRow, fromNum, toNum, catId }
  }, [colFrom, colTo, effectiveCategoryId, rowLabel])

  const handleBulkSubmit = async () => {
    if (!effectiveScreenId) {
      setBulkError('Select a screen first.')
      return
    }
    if (!bulkValidation.valid || !bulkValidation.cleanRow) {
      setBulkError(bulkValidation.error)
      return
    }

    setBulkError(null)
    setBulkSubmitting(true)
    try {
      const res = await bulkGenerateAdminSeats(effectiveScreenId, {
        rowLabel: bulkValidation.cleanRow,
        colFrom: bulkValidation.fromNum!,
        colTo: bulkValidation.toNum!,
        seatCategoryId: bulkValidation.catId!,
      })
      showToast({
        title: `Created ${res.createdCount} seat${res.createdCount === 1 ? '' : 's'}`,
        description: `Screen active seats: ${res.totalActiveSeats}`,
        variant: 'success',
      })
      seatsState.refetch()
      screensState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setBulkError(formatAdminConflictMessage(apiErr, 'seats'))
    } finally {
      setBulkSubmitting(false)
    }
  }

  const handleConfirmToggleSeat = async () => {
    if (!toggleTarget) return
    setToggleSubmitting(true)
    setToggleError(null)
    try {
      const updated = await toggleAdminSeat(toggleTarget.id, {
        isActive: !toggleTarget.isActive,
      })
      showToast({
        title: `Seat ${updated.seatNumber} ${updated.isActive ? 'activated' : 'deactivated'}`,
        variant: 'success',
      })
      setToggleTarget(null)
      seatsState.refetch()
      screensState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setToggleError(formatAdminConflictMessage(apiErr, 'seats'))
    } finally {
      setToggleSubmitting(false)
    }
  }

  const seatRowsGrouped = useMemo(() => {
    const seats = seatsState.data ?? []
    const byRow = new Map<string, SeatDto[]>()
    for (const s of seats) {
      const list = byRow.get(s.seatRow) ?? []
      list.push(s)
      byRow.set(s.seatRow, list)
    }
    return [...byRow.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([label, items]) => ({
        rowLabel: label,
        seats: [...items].sort((a, b) => a.seatCol - b.seatCol),
      }))
  }, [seatsState.data])

  const activeSeatCount = useMemo(
    () => (seatsState.data ?? []).filter((s) => s.isActive).length,
    [seatsState.data],
  )
  const totalSeatCount = seatsState.data?.length ?? 0

  const catColumns: AdminColumn<SeatCategoryDto>[] = [
    {
      key: 'name',
      header: 'Category',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => <span className="font-semibold">{row.name}</span>,
    },
    {
      key: 'mult',
      header: 'Multiplier',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.defaultMultiplier,
      cell: (row) => `${Number(row.defaultMultiplier).toFixed(2)}x`,
    },
    {
      key: 'order',
      header: 'Display Order',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.displayOrder,
      cell: (row) => row.displayOrder,
    },
  ]

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">
          Bulk Seat &amp; Category Management
        </h1>
        <p className="text-sm text-text-secondary">
          Configure pricing tiers, bulk-generate screen rows, and toggle physical seat availability
        </p>
      </div>

      {/* Seat Categories Section */}
      <Card className="space-y-3 p-4 sm:p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-base font-bold text-text-primary">Seat Categories</h2>
            <p className="text-xs text-text-secondary">
              Multipliers apply against show base price when scheduling new shows (existing show_seats stay frozen).
            </p>
          </div>
          <Button variant="primary" size="sm" onClick={openCreateCat}>
            Add Category
          </Button>
        </div>

        <AdminDataTable
          caption="Seat categories and multipliers"
          columns={catColumns}
          rows={categoriesState.data ?? []}
          getRowKey={(row) => row.id}
          loading={categoriesState.loading}
          error={categoriesState.error}
          onRetry={categoriesState.refetch}
          renderActions={(row) => (
            <Button size="sm" variant="secondary" onClick={() => openEditCat(row)}>
              Edit
            </Button>
          )}
        />
      </Card>

      {/* Screen Seat Manager */}
      <Card className="space-y-5 p-4 sm:p-5">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div className="w-full sm:w-72">
            <label htmlFor="seat-screen-select" className="mb-1 block text-xs font-semibold text-text-secondary">
              Target Auditorium Screen
            </label>
            <Select
              id="seat-screen-select"
              value={String(effectiveScreenId || '')}
              onChange={(e) => handleScreenChange(e.target.value)}
            >
              {(screensState.data?.content ?? []).map((sc) => (
                <option key={sc.id} value={sc.id}>
                  {sc.theaterName} — {sc.name} ({sc.totalSeats} active)
                </option>
              ))}
            </Select>
          </div>

          {effectiveScreenId > 0 && (
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <Badge variant="success">Active Seats: {activeSeatCount}</Badge>
              <Badge variant="neutral">Total Rows: {seatRowsGrouped.length}</Badge>
              <Badge variant="neutral">Total Physical: {totalSeatCount}</Badge>
            </div>
          )}
        </div>

        {/* Bulk Generate Form */}
        <div className="space-y-3 rounded-xl border border-border bg-canvas/50 p-4">
          <h3 className="text-sm font-bold text-text-primary">Bulk Create Seats</h3>
          <p className="text-xs text-text-secondary">
            Generates contiguous seats in one row (up to {MAX_BULK_SEATS} seats per request; typical rows 1–30).
          </p>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-4">
            <FormField label="Row Label" htmlFor="bulk-row-label" required>
              <Input
                id="bulk-row-label"
                value={rowLabel}
                onChange={(e) => setRowLabel(e.target.value.toUpperCase())}
                placeholder="A"
                maxLength={8}
              />
            </FormField>

            <FormField label="Column From" htmlFor="bulk-col-from" required>
              <Input
                id="bulk-col-from"
                type="number"
                min={1}
                value={colFrom}
                onChange={(e) => setColFrom(e.target.value)}
              />
            </FormField>

            <FormField label="Column To" htmlFor="bulk-col-to" required>
              <Input
                id="bulk-col-to"
                type="number"
                min={1}
                value={colTo}
                onChange={(e) => setColTo(e.target.value)}
              />
            </FormField>

            <FormField label="Category" htmlFor="bulk-category" required>
              <Select
                id="bulk-category"
                value={effectiveCategoryId}
                onChange={(e) => setBulkCategoryId(e.target.value)}
              >
                {(categoriesState.data ?? []).map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name} ({Number(c.defaultMultiplier).toFixed(2)}x)
                  </option>
                ))}
              </Select>
            </FormField>
          </div>

          {bulkValidation.preview.length > 0 ? (
            <div className="space-y-1.5">
              <p className="text-xs font-semibold text-text-secondary">
                Preview ({bulkValidation.preview.length} seat
                {bulkValidation.preview.length === 1 ? '' : 's'} to create):
              </p>
              <div className="flex flex-wrap gap-1.5">
                {bulkValidation.preview.slice(0, 24).map((label) => (
                  <span
                    key={label}
                    className="rounded border border-border bg-surface px-2 py-0.5 font-mono text-[11px] font-medium text-text-primary"
                  >
                    {label}
                  </span>
                ))}
                {bulkValidation.preview.length > 24 && (
                  <span className="px-2 py-0.5 text-xs text-text-muted">
                    +{bulkValidation.preview.length - 24} more
                  </span>
                )}
              </div>
            </div>
          ) : (
            bulkValidation.error && (
              <p className="text-xs font-medium text-warning">{bulkValidation.error}</p>
            )
          )}

          {bulkError && (
            <p
              role="alert"
              className="rounded-lg border border-danger/30 bg-danger-bg px-3 py-2 text-xs font-semibold text-danger"
            >
              {bulkError}
            </p>
          )}

          <div className="flex justify-end">
            <Button
              variant="primary"
              loading={bulkSubmitting}
              disabled={!bulkValidation.valid || !effectiveScreenId}
              onClick={handleBulkSubmit}
            >
              Generate Seats
            </Button>
          </div>
        </div>

        {/* Visual Grid */}
        <div className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-bold text-text-primary">Screen Seat Grid</h3>
            <p className="text-xs text-text-muted">
              Click any seat to toggle active/inactive. Historical bookings and existing shows remain untouched.
            </p>
          </div>

          {seatsState.loading && (
            <div aria-busy="true">
              <SkeletonText lines={4} />
            </div>
          )}

          {seatsState.error && <ErrorState error={seatsState.error} onRetry={seatsState.refetch} />}

          {!seatsState.loading && !seatsState.error && seatRowsGrouped.length === 0 && (
            <EmptyState
              title="No seats configured for this screen"
              description="Use the Bulk Create Seats generator above to build rows."
            />
          )}

          {!seatsState.loading && !seatsState.error && seatRowsGrouped.length > 0 && (
            <div className="space-y-2 overflow-x-auto rounded-xl border border-border bg-canvas/40 p-3">
              {seatRowsGrouped.map((group) => (
                <div key={group.rowLabel} className="flex items-center gap-3">
                  <span className="w-8 shrink-0 font-mono text-xs font-bold text-text-secondary">
                    {group.rowLabel}
                  </span>
                  <div className="flex flex-wrap gap-1.5">
                    {group.seats.map((seat) => (
                      <button
                        key={seat.id}
                        type="button"
                        onClick={() => {
                          setToggleTarget(seat)
                          setToggleError(null)
                        }}
                        aria-label={`Seat ${seat.seatNumber}, ${seat.seatCategoryName}, ${seat.isActive ? 'Active' : 'Inactive'}`}
                        className={cn(
                          'min-w-[44px] rounded-md border px-2 py-1.5 text-xs font-semibold transition-colors',
                          seat.isActive
                            ? 'border-seat-available bg-success-bg text-success hover:bg-seat-available hover:text-text-inverse'
                            : 'border-dashed border-border-strong bg-surface-subtle text-text-muted line-through hover:border-text-secondary',
                        )}
                      >
                        {seat.seatNumber}
                      </button>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </Card>

      <AdminFormDialog
        open={catOpen}
        onClose={() => setCatOpen(false)}
        onSubmit={handleSubmitCategory}
        title={editingCat ? `Edit Category — ${editingCat.name}` : 'Create Seat Category'}
        submitLabel={editingCat ? 'Save Category' : 'Create Category'}
        submitting={catSubmitting}
        error={catServerError}
        size="sm"
      >
        <FormField
          label="Category Name"
          htmlFor="cat-name"
          required
          error={mergedCatErrors.name}
          hint="e.g. NORMAL, EXECUTIVE, PREMIUM, RECLINER"
        >
          <Input
            id="cat-name"
            value={catName}
            onChange={(e) => setCatName(e.target.value.toUpperCase())}
            maxLength={32}
            invalid={Boolean(mergedCatErrors.name)}
          />
        </FormField>

        <FormField
          label="Price Multiplier"
          htmlFor="cat-mult"
          required
          error={mergedCatErrors.defaultMultiplier}
        >
          <Input
            id="cat-mult"
            type="number"
            step="0.01"
            min="0.01"
            max="99.99"
            value={catMult}
            onChange={(e) => setCatMult(e.target.value)}
            invalid={Boolean(mergedCatErrors.defaultMultiplier)}
          />
        </FormField>

        <FormField
          label="Display Order"
          htmlFor="cat-order"
          required
          error={mergedCatErrors.displayOrder}
        >
          <Input
            id="cat-order"
            type="number"
            min={1}
            value={catOrder}
            onChange={(e) => setCatOrder(e.target.value)}
            invalid={Boolean(mergedCatErrors.displayOrder)}
          />
        </FormField>
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(toggleTarget)}
        onClose={() => !toggleSubmitting && setToggleTarget(null)}
        onConfirm={handleConfirmToggleSeat}
        title={toggleTarget?.isActive ? 'Deactivate Seat?' : 'Reactivate Seat?'}
        description={
          toggleTarget
            ? `${toggleTarget.isActive ? 'Deactivate' : 'Reactivate'} seat ${toggleTarget.seatNumber} (${toggleTarget.seatCategoryName})?`
            : ''
        }
        consequence="Deactivating preserves existing show_seats and historical booking_seats; only future scheduled shows exclude inactive seats and screen totalSeats updates automatically."
        confirmLabel={toggleTarget?.isActive ? 'Deactivate Seat' : 'Reactivate Seat'}
        variant={toggleTarget?.isActive ? 'danger' : 'primary'}
        loading={toggleSubmitting}
        error={toggleError}
      />
    </div>
  )
}

export default AdminSeatsPage
