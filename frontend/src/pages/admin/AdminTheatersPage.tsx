import { useCallback, useState } from 'react'
import {
  createAdminTheater,
  deleteAdminTheater,
  listAdminCities,
  listAdminTheaters,
  updateAdminTheater,
} from '../../api'
import { useToast } from '../../app/toast-context'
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
  ImageUrlField,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  validateIanaRegionTimezone,
  validateOptionalHttpUrl,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminTheaterDto, ApiError, TheaterRequest } from '../../types'

const COMMON_IANA_TIMEZONES = [
  'Asia/Kolkata',
  'Asia/Dubai',
  'Asia/Singapore',
  'Asia/Tokyo',
  'Europe/London',
  'Europe/Paris',
  'America/New_York',
  'America/Chicago',
  'America/Los_Angeles',
  'Australia/Sydney',
] as const

export function AdminTheatersPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { search: '', cityId: '' },
  })

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<AdminTheaterDto | null>(null)
  const [cityId, setCityId] = useState('')
  const [name, setName] = useState('')
  const [area, setArea] = useState('')
  const [address, setAddress] = useState('')
  const [timezone, setTimezone] = useState('Asia/Kolkata')
  const [logoUrl, setLogoUrl] = useState('')
  const [allowsCancellation, setAllowsCancellation] = useState(true)
  const [isActive, setIsActive] = useState(true)
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [deleteTarget, setDeleteTarget] = useState<AdminTheaterDto | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const citiesState = useAsync(
    useCallback((signal) => listAdminCities({ page: 0, size: 50 }, signal), []),
    [],
  )

  const theatersState = useAsync(
    useCallback(
      (signal) =>
        listAdminTheaters(
          {
            cityId: filters.cityId ? Number.parseInt(filters.cityId, 10) : undefined,
            search: filters.search?.trim() || undefined,
            page,
            size,
          },
          signal,
        ),
      [filters.cityId, filters.search, page, size],
    ),
    [filters.cityId, filters.search, page, size],
  )

  const openCreate = () => {
    setEditing(null)
    const defaultCity =
      filters.cityId || String(citiesState.data?.content?.[0]?.id ?? '')
    setCityId(defaultCity)
    setName('')
    setArea('')
    setAddress('')
    setTimezone('Asia/Kolkata')
    setLogoUrl('')
    setAllowsCancellation(true)
    setIsActive(true)
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEdit = (theater: AdminTheaterDto) => {
    setEditing(theater)
    setCityId(String(theater.cityId))
    setName(theater.name)
    setArea(theater.area ?? '')
    setAddress(theater.address)
    setTimezone(theater.timezone)
    setLogoUrl(theater.logoUrl ?? '')
    setAllowsCancellation(theater.allowsCancellation)
    setIsActive(theater.isActive)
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
    const parsedCityId = Number.parseInt(cityId, 10)
    const cleanName = name.trim()
    const cleanAddress = address.trim()
    const tzError = validateIanaRegionTimezone(timezone)
    const logoErr = validateOptionalHttpUrl(logoUrl)

    if (!Number.isFinite(parsedCityId) || parsedCityId <= 0) {
      errors.cityId = 'Select a valid city'
    }
    if (!cleanName) errors.name = 'Theatre name is required'
    else if (cleanName.length > 255) errors.name = 'Theatre name must not exceed 255 characters'
    if (area.trim().length > 120) errors.area = 'Area must not exceed 120 characters'
    if (!cleanAddress) errors.address = 'Address is required'
    if (tzError) errors.timezone = tzError
    if (logoErr) errors.logoUrl = logoErr

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      const payload: TheaterRequest = {
        cityId: parsedCityId,
        name: cleanName,
        area: area.trim() || null,
        address: cleanAddress,
        timezone: timezone.trim(),
        logoUrl: logoUrl.trim() || null,
        allowsCancellation,
        isActive,
      }
      if (editing) {
        const updated = await updateAdminTheater(editing.id, payload)
        showToast({ title: 'Theatre updated', description: updated.name, variant: 'success' })
      } else {
        const created = await createAdminTheater(payload)
        showToast({ title: 'Theatre created', description: created.name, variant: 'success' })
      }
      setFormOpen(false)
      theatersState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'theatres') }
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
      await deleteAdminTheater(deleteTarget.id)
      showToast({ title: 'Theatre deleted', description: deleteTarget.name, variant: 'info' })
      setDeleteTarget(null)
      theatersState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(formatAdminConflictMessage(apiErr, 'screens or shows'))
    } finally {
      setDeleting(false)
    }
  }

  const columns: AdminColumn<AdminTheaterDto>[] = [
    {
      key: 'name',
      header: 'Theatre',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => (
        <div className="min-w-[180px]">
          <p className="font-semibold text-text-primary">{row.name}</p>
          <p className="text-xs text-text-secondary">
            {row.area ? `${row.area} · ` : ''}
            {row.cityName}, {row.cityState}
          </p>
        </div>
      ),
    },
    {
      key: 'timezone',
      header: 'Timezone',
      cell: (row) => <span className="font-mono text-xs">{row.timezone}</span>,
    },
    {
      key: 'cancel',
      header: 'Cancellation',
      cell: (row) => (
        <StatusBadge
          label={row.allowsCancellation ? 'Allowed' : 'Non-cancellable'}
          variant={row.allowsCancellation ? 'info' : 'warning'}
        />
      ),
    },
    {
      key: 'active',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.isActive,
      cell: (row) => <StatusBadge active={row.isActive} />,
    },
  ]

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">Theatre Management</h1>
        <p className="text-sm text-text-secondary">
          Configure cinema venues, IANA timezones, cancellation policies, and active status
        </p>
      </div>

      <AdminToolbar
        search={filters.search ?? ''}
        onSearchChange={(val) => setFilter('search', val)}
        searchPlaceholder="Search theatre or area…"
        searchLabel="Search theatres"
        hasActiveFilters={Boolean(filters.search || filters.cityId)}
        onReset={resetFilters}
        createLabel="Add Theatre"
        onCreate={openCreate}
      >
        <div className="w-full sm:w-48">
          <label htmlFor="theater-city-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            City Filter
          </label>
          <Select
            id="theater-city-filter"
            value={filters.cityId ?? ''}
            onChange={(e) => setFilter('cityId', e.target.value)}
          >
            <option value="">All Cities</option>
            {(citiesState.data?.content ?? []).map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}, {c.state}
              </option>
            ))}
          </Select>
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Configured theatres"
        columns={columns}
        rows={theatersState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={theatersState.loading}
        error={theatersState.error}
        onRetry={theatersState.refetch}
        page={theatersState.data?.page ?? page}
        totalPages={theatersState.data?.totalPages ?? 1}
        totalElements={theatersState.data?.totalElements}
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
        title={editing ? `Edit Theatre — ${editing.name}` : 'Create Theatre'}
        submitLabel={editing ? 'Save Changes' : 'Create Theatre'}
        submitting={submitting}
        error={serverError}
        size="md"
      >
        <FormField label="City" htmlFor="theater-city" required error={mergedFieldErrors.cityId}>
          <Select
            id="theater-city"
            value={cityId}
            onChange={(e) => setCityId(e.target.value)}
          >
            <option value="">Select a city</option>
            {(citiesState.data?.content ?? []).map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}, {c.state}
              </option>
            ))}
          </Select>
        </FormField>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <FormField
            label="Theatre Name"
            htmlFor="theater-name"
            required
            error={mergedFieldErrors.name}
          >
            <Input
              id="theater-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              maxLength={255}
              invalid={Boolean(mergedFieldErrors.name)}
            />
          </FormField>

          <FormField label="Area / Locality" htmlFor="theater-area" error={mergedFieldErrors.area}>
            <Input
              id="theater-area"
              value={area}
              onChange={(e) => setArea(e.target.value)}
              maxLength={120}
              invalid={Boolean(mergedFieldErrors.area)}
            />
          </FormField>
        </div>

        <FormField
          label="Full Address"
          htmlFor="theater-address"
          required
          error={mergedFieldErrors.address}
        >
          <Input
            id="theater-address"
            value={address}
            onChange={(e) => setAddress(e.target.value)}
            invalid={Boolean(mergedFieldErrors.address)}
          />
        </FormField>

        <FormField
          label="IANA Timezone"
          htmlFor="theater-timezone"
          required
          error={mergedFieldErrors.timezone}
          hint="Region ID such as Asia/Kolkata or America/New_York (fixed offsets rejected)"
        >
          <Input
            id="theater-timezone"
            list="iana-timezone-suggestions"
            value={timezone}
            onChange={(e) => setTimezone(e.target.value)}
            maxLength={64}
            invalid={Boolean(mergedFieldErrors.timezone)}
          />
          <datalist id="iana-timezone-suggestions">
            {COMMON_IANA_TIMEZONES.map((tz) => (
              <option key={tz} value={tz} />
            ))}
          </datalist>
        </FormField>

        <ImageUrlField
          label="Logo URL"
          value={logoUrl}
          onChange={setLogoUrl}
          error={mergedFieldErrors.logoUrl}
          previewTitle={`${name || 'Theatre'} logo`}
        />

        <div className="flex flex-wrap gap-6 pt-1">
          <Toggle
            id="theater-allows-cancel"
            checked={allowsCancellation}
            onChange={setAllowsCancellation}
            label="Allows customer cancellation"
          />
          <Toggle
            id="theater-active"
            checked={isActive}
            onChange={setIsActive}
            label="Theatre is Active"
          />
        </div>
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => !deleting && setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
        title="Delete Theatre?"
        description={deleteTarget ? `Delete "${deleteTarget.name}"?` : ''}
        consequence="Blocked (409 Conflict) if screens or shows reference this theatre; deactivate it instead."
        confirmLabel="Delete Theatre"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminTheatersPage
