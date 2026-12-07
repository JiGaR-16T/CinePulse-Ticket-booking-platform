import { useCallback, useState } from 'react'
import {
  createAdminCoupon,
  deleteAdminCoupon,
  listAdminCoupons,
  updateAdminCoupon,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { Price } from '../../components/common/Price'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Toggle } from '../../components/ui/CheckboxRadioToggle'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  ConfirmDialog,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminCouponDto, AdminCouponRequest, ApiError, DiscountType } from '../../types'

function toLocalDateTimeInput(isoUtc: string): string {
  const dt = new Date(isoUtc)
  if (Number.isNaN(dt.getTime())) return ''
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${dt.getUTCFullYear()}-${pad(dt.getUTCMonth() + 1)}-${pad(dt.getUTCDate())}T${pad(dt.getUTCHours())}:${pad(dt.getUTCMinutes())}`
}

function toIsoUtcFromInput(raw: string): string | null {
  const trimmed = raw.trim()
  if (!trimmed) return null
  if (/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?$/.test(trimmed)) {
    return trimmed.length === 16 ? `${trimmed}:00Z` : `${trimmed}Z`
  }
  const parsed = Date.parse(trimmed)
  return Number.isFinite(parsed) ? new Date(parsed).toISOString() : null
}

export function AdminCouponsPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { search: '', isActive: '' },
  })

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<AdminCouponDto | null>(null)
  const [code, setCode] = useState('')
  const [description, setDescription] = useState('')
  const [discountType, setDiscountType] = useState<DiscountType>('PERCENTAGE')
  const [discountValue, setDiscountValue] = useState('20')
  const [maxDiscount, setMaxDiscount] = useState('150')
  const [minOrderAmount, setMinOrderAmount] = useState('300')
  const [validFrom, setValidFrom] = useState('')
  const [validUntil, setValidUntil] = useState('')
  const [usageLimit, setUsageLimit] = useState('500')
  const [maxUsesPerUser, setMaxUsesPerUser] = useState('1')
  const [isActive, setIsActive] = useState(true)

  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [deleteTarget, setDeleteTarget] = useState<AdminCouponDto | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const couponsState = useAsync(
    useCallback(
      (signal) =>
        listAdminCoupons(
          {
            search: filters.search?.trim() || undefined,
            isActive:
              filters.isActive === 'true'
                ? true
                : filters.isActive === 'false'
                  ? false
                  : undefined,
            page,
            size,
          },
          signal,
        ),
      [filters.isActive, filters.search, page, size],
    ),
    [filters.isActive, filters.search, page, size],
  )

  const openCreate = () => {
    setEditing(null)
    setCode('')
    setDescription('')
    setDiscountType('PERCENTAGE')
    setDiscountValue('20')
    setMaxDiscount('150')
    setMinOrderAmount('300')
    const now = new Date()
    const in30Days = new Date(now.getTime() + 30 * 86_400_000)
    setValidFrom(toLocalDateTimeInput(now.toISOString()))
    setValidUntil(toLocalDateTimeInput(in30Days.toISOString()))
    setUsageLimit('100')
    setMaxUsesPerUser('1')
    setIsActive(true)
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEdit = (coupon: AdminCouponDto) => {
    setEditing(coupon)
    setCode(coupon.code)
    setDescription(coupon.description)
    setDiscountType(coupon.discountType)
    setDiscountValue(String(coupon.discountValue))
    setMaxDiscount(coupon.maxDiscount !== null ? String(coupon.maxDiscount) : '')
    setMinOrderAmount(String(coupon.minOrderAmount))
    setValidFrom(toLocalDateTimeInput(coupon.validFrom))
    setValidUntil(toLocalDateTimeInput(coupon.validUntil))
    setUsageLimit(String(coupon.usageLimit))
    setMaxUsesPerUser(String(coupon.maxUsesPerUser))
    setIsActive(coupon.isActive)
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const mergedFieldErrors = {
    ...(serverError ? fieldErrors(serverError) : {}),
    ...clientErrors,
  }

  const handleSubmit = async () => {
    const errors: Record<string, string> = {}
    const cleanCode = code.trim().toUpperCase()
    const cleanDesc = description.trim()
    const parsedVal = Number(discountValue)
    const parsedMaxDisc = maxDiscount.trim() ? Number(maxDiscount) : null
    const parsedMinOrder = Number(minOrderAmount)
    const parsedUsageLimit = Number.parseInt(usageLimit, 10)
    const parsedMaxPerUser = Number.parseInt(maxUsesPerUser, 10)
    const fromIso = toIsoUtcFromInput(validFrom)
    const untilIso = toIsoUtcFromInput(validUntil)

    if (!/^[A-Za-z0-9_-]{2,32}$/.test(cleanCode)) {
      errors.code = 'Code must be 2-32 chars (letters, digits, _, -)'
    }
    if (!cleanDesc || cleanDesc.length > 255) {
      errors.description = 'Description is required (max 255 characters)'
    }
    if (!Number.isFinite(parsedVal) || parsedVal <= 0) {
      errors.discountValue = 'Discount value must be greater than zero'
    } else if (discountType === 'PERCENTAGE' && (parsedVal < 1 || parsedVal > 100)) {
      errors.discountValue = 'Percentage discount must be between 1 and 100'
    }
    if (parsedMaxDisc !== null && (!Number.isFinite(parsedMaxDisc) || parsedMaxDisc < 0)) {
      errors.maxDiscount = 'Max discount must be non-negative'
    }
    if (!Number.isFinite(parsedMinOrder) || parsedMinOrder < 0) {
      errors.minOrderAmount = 'Min order amount must be >= 0'
    }
    if (!fromIso) errors.validFrom = 'Valid from date/time is required'
    if (!untilIso) errors.validUntil = 'Valid until date/time is required'
    if (fromIso && untilIso && Date.parse(untilIso) <= Date.parse(fromIso)) {
      errors.validUntil = 'Valid until must be strictly after valid from'
    }
    if (!Number.isFinite(parsedUsageLimit) || parsedUsageLimit < 1) {
      errors.usageLimit = 'Usage limit must be at least 1'
    }
    if (!Number.isFinite(parsedMaxPerUser) || parsedMaxPerUser < 1) {
      errors.maxUsesPerUser = 'Per-user limit must be at least 1'
    }

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      const payload: AdminCouponRequest = {
        code: cleanCode,
        description: cleanDesc,
        discountType,
        discountValue: Math.round(parsedVal * 100) / 100,
        maxDiscount: parsedMaxDisc !== null ? Math.round(parsedMaxDisc * 100) / 100 : null,
        minOrderAmount: Math.round(parsedMinOrder * 100) / 100,
        validFrom: fromIso!,
        validUntil: untilIso!,
        usageLimit: parsedUsageLimit,
        maxUsesPerUser: parsedMaxPerUser,
        isActive,
      }
      if (editing) {
        const updated = await updateAdminCoupon(editing.id, payload)
        showToast({ title: 'Coupon updated', description: updated.code, variant: 'success' })
      } else {
        const created = await createAdminCoupon(payload)
        showToast({ title: 'Coupon created', description: created.code, variant: 'success' })
      }
      setFormOpen(false)
      couponsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'coupon') }
          : apiErr,
      )
    } finally {
      setSubmitting(false)
    }
  }

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return
    setDeleting(true)
    setDeleteError(null)
    try {
      await deleteAdminCoupon(deleteTarget.id)
      showToast({ title: 'Coupon deleted', description: deleteTarget.code, variant: 'info' })
      setDeleteTarget(null)
      couponsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(
        apiErr.status === 409
          ? `${apiErr.detail} — Redeemed coupons cannot be deleted; deactivate via Edit instead.`
          : formatAdminConflictMessage(apiErr, 'coupon'),
      )
    } finally {
      setDeleting(false)
    }
  }

  const columns: AdminColumn<AdminCouponDto>[] = [
    {
      key: 'code',
      header: 'Coupon Code',
      sortable: true,
      sortValue: (row) => row.code,
      cell: (row) => (
        <div className="min-w-[140px]">
          <p className="font-mono text-xs font-bold text-text-primary">{row.code}</p>
          <p className="line-clamp-1 text-xs text-text-secondary">{row.description}</p>
        </div>
      ),
    },
    {
      key: 'discount',
      header: 'Discount',
      cell: (row) => (
        <div className="text-xs">
          <Badge variant="crimson">
            {row.discountType === 'PERCENTAGE'
              ? `${row.discountValue}% OFF`
              : `FLAT ₹${row.discountValue}`}
          </Badge>
          {row.maxDiscount !== null && (
            <p className="mt-0.5 text-text-muted">Max: ₹{row.maxDiscount}</p>
          )}
        </div>
      ),
    },
    {
      key: 'minOrder',
      header: 'Min Order',
      align: 'right',
      cell: (row) => <Price amount={row.minOrderAmount} />,
    },
    {
      key: 'usage',
      header: 'Redemptions',
      align: 'right',
      cell: (row) => (
        <span className="text-xs font-semibold">
          {row.usedCount} / {row.usageLimit} (max {row.maxUsesPerUser}/user)
        </span>
      ),
    },
    {
      key: 'validity',
      header: 'Validity (UTC)',
      cell: (row) => (
        <div className="min-w-[160px] text-xs text-text-secondary">
          <p>From: {formatUtcInstant(row.validFrom, 'UTC')}</p>
          <p>Until: {formatUtcInstant(row.validUntil, 'UTC')}</p>
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.isActive,
      cell: (row) => <StatusBadge active={row.isActive} />,
    },
  ]

  const hasActiveFilters = Boolean(filters.search || filters.isActive)

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">Coupon Management</h1>
        <p className="text-sm text-text-secondary">
          Create and manage promotional discount rules, validity windows, and usage caps
        </p>
      </div>

      <AdminToolbar
        search={filters.search ?? ''}
        onSearchChange={(val) => setFilter('search', val)}
        searchPlaceholder="Search coupon code…"
        searchLabel="Search coupons"
        hasActiveFilters={hasActiveFilters}
        onReset={resetFilters}
        createLabel="Add Coupon"
        onCreate={openCreate}
      >
        <div className="w-full sm:w-40">
          <label htmlFor="coupon-active-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Active Status
          </label>
          <Select
            id="coupon-active-filter"
            value={filters.isActive ?? ''}
            onChange={(e) => setFilter('isActive', e.target.value)}
          >
            <option value="">All Coupons</option>
            <option value="true">Active</option>
            <option value="false">Inactive</option>
          </Select>
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Promotional coupons and usage counters"
        columns={columns}
        rows={couponsState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={couponsState.loading}
        error={couponsState.error}
        onRetry={couponsState.refetch}
        page={couponsState.data?.page ?? page}
        totalPages={couponsState.data?.totalPages ?? 1}
        totalElements={couponsState.data?.totalElements}
        onPageChange={setPage}
        renderActions={(row) => (
          <>
            <Button size="sm" variant="secondary" onClick={() => openEdit(row)}>
              Edit
            </Button>
            <Button
              size="sm"
              variant="danger"
              onClick={() => {
                setDeleteTarget(row)
                setDeleteError(null)
              }}
            >
              Delete
            </Button>
          </>
        )}
      />

      <AdminFormDialog
        open={formOpen}
        onClose={() => setFormOpen(false)}
        onSubmit={handleSubmit}
        title={editing ? `Edit Coupon — ${editing.code}` : 'Create Coupon'}
        submitLabel={editing ? 'Save Changes' : 'Create Coupon'}
        submitting={submitting}
        error={serverError}
        size="lg"
      >
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <FormField label="Coupon Code" htmlFor="cpn-code" required error={mergedFieldErrors.code}>
            <Input
              id="cpn-code"
              value={code}
              onChange={(e) => setCode(e.target.value.toUpperCase())}
              placeholder="WELCOME20"
              maxLength={32}
              invalid={Boolean(mergedFieldErrors.code)}
            />
          </FormField>

          <FormField
            label="Discount Type"
            htmlFor="cpn-type"
            required
            error={mergedFieldErrors.discountType}
          >
            <Select
              id="cpn-type"
              value={discountType}
              onChange={(e) => setDiscountType(e.target.value as DiscountType)}
            >
              <option value="PERCENTAGE">PERCENTAGE (%)</option>
              <option value="FLAT">FLAT (₹)</option>
            </Select>
          </FormField>

          <FormField
            label={discountType === 'PERCENTAGE' ? 'Discount Percent (1-100)' : 'Flat Discount (INR)'}
            htmlFor="cpn-val"
            required
            error={mergedFieldErrors.discountValue}
          >
            <Input
              id="cpn-val"
              type="number"
              step="0.01"
              min="0.01"
              value={discountValue}
              onChange={(e) => setDiscountValue(e.target.value)}
              invalid={Boolean(mergedFieldErrors.discountValue)}
            />
          </FormField>

          <FormField
            label="Max Discount Cap (INR, optional)"
            htmlFor="cpn-max-disc"
            error={mergedFieldErrors.maxDiscount}
          >
            <Input
              id="cpn-max-disc"
              type="number"
              step="0.01"
              min="0"
              value={maxDiscount}
              onChange={(e) => setMaxDiscount(e.target.value)}
              invalid={Boolean(mergedFieldErrors.maxDiscount)}
            />
          </FormField>

          <FormField
            label="Min Order Amount (INR)"
            htmlFor="cpn-min-order"
            required
            error={mergedFieldErrors.minOrderAmount}
          >
            <Input
              id="cpn-min-order"
              type="number"
              step="0.01"
              min="0"
              value={minOrderAmount}
              onChange={(e) => setMinOrderAmount(e.target.value)}
              invalid={Boolean(mergedFieldErrors.minOrderAmount)}
            />
          </FormField>

          <div className="grid grid-cols-2 gap-2">
            <FormField
              label="Total Limit"
              htmlFor="cpn-usage-limit"
              required
              error={mergedFieldErrors.usageLimit}
            >
              <Input
                id="cpn-usage-limit"
                type="number"
                min={1}
                value={usageLimit}
                onChange={(e) => setUsageLimit(e.target.value)}
                invalid={Boolean(mergedFieldErrors.usageLimit)}
              />
            </FormField>
            <FormField
              label="Per-User Limit"
              htmlFor="cpn-per-user"
              required
              error={mergedFieldErrors.maxUsesPerUser}
            >
              <Input
                id="cpn-per-user"
                type="number"
                min={1}
                value={maxUsesPerUser}
                onChange={(e) => setMaxUsesPerUser(e.target.value)}
                invalid={Boolean(mergedFieldErrors.maxUsesPerUser)}
              />
            </FormField>
          </div>

          <FormField
            label="Valid From (UTC)"
            htmlFor="cpn-valid-from"
            required
            error={mergedFieldErrors.validFrom}
          >
            <Input
              id="cpn-valid-from"
              type="datetime-local"
              value={validFrom}
              onChange={(e) => setValidFrom(e.target.value)}
              invalid={Boolean(mergedFieldErrors.validFrom)}
            />
          </FormField>

          <FormField
            label="Valid Until (UTC)"
            htmlFor="cpn-valid-until"
            required
            error={mergedFieldErrors.validUntil}
          >
            <Input
              id="cpn-valid-until"
              type="datetime-local"
              value={validUntil}
              onChange={(e) => setValidUntil(e.target.value)}
              invalid={Boolean(mergedFieldErrors.validUntil)}
            />
          </FormField>
        </div>

        <FormField
          label="Description"
          htmlFor="cpn-desc"
          required
          error={mergedFieldErrors.description}
        >
          <Input
            id="cpn-desc"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            maxLength={255}
            invalid={Boolean(mergedFieldErrors.description)}
          />
        </FormField>

        <Toggle
          id="cpn-active"
          checked={isActive}
          onChange={setIsActive}
          label="Coupon is Active"
        />
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => !deleting && setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
        title="Delete Coupon?"
        description={deleteTarget ? `Permanently delete coupon "${deleteTarget.code}"?` : ''}
        consequence="Coupons already referenced in coupon_usage cannot be deleted (409 Conflict — deactivate via Edit instead)."
        confirmLabel="Delete Coupon"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminCouponsPage
