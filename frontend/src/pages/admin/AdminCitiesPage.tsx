import { useCallback, useState } from 'react'
import {
  createAdminCity,
  deleteAdminCity,
  listAdminCities,
  updateAdminCity,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { Button } from '../../components/ui/Button'
import { Checkbox } from '../../components/ui/CheckboxRadioToggle'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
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
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { ApiError, CityDto } from '../../types'

export function AdminCitiesPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { search: '' },
  })

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<CityDto | null>(null)
  const [name, setName] = useState('')
  const [stateName, setStateName] = useState('')
  const [isPopular, setIsPopular] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [deleteTarget, setDeleteTarget] = useState<CityDto | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const citiesState = useAsync(
    useCallback(
      (signal) =>
        listAdminCities(
          { search: filters.search?.trim() || undefined, page, size },
          signal,
        ),
      [filters.search, page, size],
    ),
    [filters.search, page, size],
  )

  const openCreate = () => {
    setEditing(null)
    setName('')
    setStateName('')
    setIsPopular(false)
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEdit = (city: CityDto) => {
    setEditing(city)
    setName(city.name)
    setStateName(city.state)
    setIsPopular(city.isPopular)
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
    const cleanName = name.trim()
    const cleanState = stateName.trim()
    if (!cleanName) errors.name = 'City name is required'
    else if (cleanName.length > 100) errors.name = 'City name must not exceed 100 characters'
    if (!cleanState) errors.state = 'State is required'
    else if (cleanState.length > 100) errors.state = 'State must not exceed 100 characters'

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      const payload = { name: cleanName, state: cleanState, isPopular }
      if (editing) {
        const updated = await updateAdminCity(editing.id, payload)
        showToast({
          title: 'City updated',
          description: `${updated.name}, ${updated.state}`,
          variant: 'success',
        })
      } else {
        const created = await createAdminCity(payload)
        showToast({
          title: 'City created',
          description: `${created.name}, ${created.state}`,
          variant: 'success',
        })
      }
      setFormOpen(false)
      citiesState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'cities') }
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
      await deleteAdminCity(deleteTarget.id)
      showToast({
        title: 'City deleted',
        description: `${deleteTarget.name}, ${deleteTarget.state}`,
        variant: 'info',
      })
      setDeleteTarget(null)
      citiesState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(formatAdminConflictMessage(apiErr, 'theatres'))
    } finally {
      setDeleting(false)
    }
  }

  const columns: AdminColumn<CityDto>[] = [
    {
      key: 'name',
      header: 'City',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => <span className="font-semibold text-text-primary">{row.name}</span>,
    },
    {
      key: 'state',
      header: 'State',
      sortable: true,
      sortValue: (row) => row.state,
      cell: (row) => row.state,
    },
    {
      key: 'popular',
      header: 'Popular',
      sortable: true,
      sortValue: (row) => row.isPopular,
      cell: (row) => (
        <StatusBadge
          label={row.isPopular ? 'Popular' : 'Standard'}
          variant={row.isPopular ? 'crimson' : 'neutral'}
        />
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">City Management</h1>
        <p className="text-sm text-text-secondary">
          Configure serviceable cities and states (unique per city and state pair)
        </p>
      </div>

      <AdminToolbar
        search={filters.search ?? ''}
        onSearchChange={(val) => setFilter('search', val)}
        searchPlaceholder="Search city or state…"
        searchLabel="Search cities"
        hasActiveFilters={Boolean(filters.search)}
        onReset={resetFilters}
        createLabel="Add City"
        onCreate={openCreate}
      />

      <AdminDataTable
        caption="Configured cities"
        columns={columns}
        rows={citiesState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={citiesState.loading}
        error={citiesState.error}
        onRetry={citiesState.refetch}
        page={citiesState.data?.page ?? page}
        totalPages={citiesState.data?.totalPages ?? 1}
        totalElements={citiesState.data?.totalElements}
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
        title={editing ? `Edit City — ${editing.name}` : 'Create City'}
        submitLabel={editing ? 'Save Changes' : 'Create City'}
        submitting={submitting}
        error={serverError}
        size="sm"
      >
        <FormField label="City Name" htmlFor="city-name" required error={mergedFieldErrors.name}>
          <Input
            id="city-name"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="e.g. Mumbai"
            maxLength={100}
            invalid={Boolean(mergedFieldErrors.name)}
          />
        </FormField>

        <FormField label="State" htmlFor="city-state" required error={mergedFieldErrors.state}>
          <Input
            id="city-state"
            value={stateName}
            onChange={(e) => setStateName(e.target.value)}
            placeholder="e.g. Maharashtra"
            maxLength={100}
            invalid={Boolean(mergedFieldErrors.state)}
          />
        </FormField>

        <Checkbox
          id="city-popular"
          checked={isPopular}
          onChange={(e) => setIsPopular(e.target.checked)}
          label="Show in Popular Cities rail"
        />
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => !deleting && setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
        title="Delete City?"
        description={
          deleteTarget
            ? `Permanently delete ${deleteTarget.name}, ${deleteTarget.state}?`
            : ''
        }
        consequence="Deletion is blocked (409 Conflict) if any theatres reference this city. Writes ADMIN_CITY_DELETE to audit_logs."
        confirmLabel="Delete City"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminCitiesPage
