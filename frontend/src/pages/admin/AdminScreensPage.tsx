import { useCallback, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  createAdminScreen,
  deleteAdminScreen,
  listAdminFormats,
  listAdminScreens,
  listAdminTheaters,
  updateAdminScreen,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  ConfirmDialog,
  MultiSelectChips,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminScreenDto, ApiError, ScreenRequest } from '../../types'

export function AdminScreensPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { theaterId: '' },
  })

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<AdminScreenDto | null>(null)
  const [theaterId, setTheaterId] = useState('')
  const [name, setName] = useState('')
  const [soundType, setSoundType] = useState('')
  const [formatIds, setFormatIds] = useState<number[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [deleteTarget, setDeleteTarget] = useState<AdminScreenDto | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const theatersState = useAsync(
    useCallback((signal) => listAdminTheaters({ page: 0, size: 50 }, signal), []),
    [],
  )
  const formatsState = useAsync(useCallback((signal) => listAdminFormats(signal), []), [])

  const screensState = useAsync(
    useCallback(
      (signal) =>
        listAdminScreens(
          {
            theaterId: filters.theaterId ? Number.parseInt(filters.theaterId, 10) : undefined,
            page,
            size,
          },
          signal,
        ),
      [filters.theaterId, page, size],
    ),
    [filters.theaterId, page, size],
  )

  const openCreate = () => {
    setEditing(null)
    setTheaterId(filters.theaterId || String(theatersState.data?.content?.[0]?.id ?? ''))
    setName('')
    setSoundType('Dolby Atmos')
    setFormatIds([])
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEdit = (screen: AdminScreenDto) => {
    setEditing(screen)
    setTheaterId(String(screen.theaterId))
    setName(screen.name)
    setSoundType(screen.soundType ?? '')
    setFormatIds(screen.formats.map((f) => f.id))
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
    const parsedTheaterId = Number.parseInt(theaterId, 10)
    const cleanName = name.trim()

    if (!Number.isFinite(parsedTheaterId) || parsedTheaterId <= 0) {
      errors.theaterId = 'Select a theatre'
    }
    if (!cleanName) errors.name = 'Screen name is required'
    else if (cleanName.length > 100) errors.name = 'Screen name must not exceed 100 characters'
    if (soundType.trim().length > 64) {
      errors.soundType = 'Sound type must not exceed 64 characters'
    }
    if (formatIds.length === 0) {
      errors.formatIds = 'Select at least one supported projection format'
    }

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      const payload: ScreenRequest = {
        theaterId: parsedTheaterId,
        name: cleanName,
        soundType: soundType.trim() || null,
        formatIds,
      }
      if (editing) {
        const updated = await updateAdminScreen(editing.id, payload)
        showToast({ title: 'Screen updated', description: updated.name, variant: 'success' })
      } else {
        const created = await createAdminScreen(payload)
        showToast({ title: 'Screen created', description: created.name, variant: 'success' })
      }
      setFormOpen(false)
      screensState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'screens') }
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
      await deleteAdminScreen(deleteTarget.id)
      showToast({ title: 'Screen deleted', description: deleteTarget.name, variant: 'info' })
      setDeleteTarget(null)
      screensState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(formatAdminConflictMessage(apiErr, 'seats or shows'))
    } finally {
      setDeleting(false)
    }
  }

  const columns: AdminColumn<AdminScreenDto>[] = [
    {
      key: 'name',
      header: 'Screen',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => (
        <div className="min-w-[150px]">
          <p className="font-semibold text-text-primary">{row.name}</p>
          <p className="text-xs text-text-secondary">{row.theaterName}</p>
        </div>
      ),
    },
    {
      key: 'sound',
      header: 'Sound System',
      cell: (row) => row.soundType || '—',
    },
    {
      key: 'formats',
      header: 'Supported Formats',
      cell: (row) => (
        <div className="flex flex-wrap gap-1">
          {row.formats.map((f) => (
            <Badge key={f.id} variant="info">
              {f.code}
            </Badge>
          ))}
        </div>
      ),
    },
    {
      key: 'seats',
      header: 'Active Seats',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.totalSeats,
      cell: (row) => <span className="font-semibold">{row.totalSeats}</span>,
    },
  ]

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">Screen Management</h1>
        <p className="text-sm text-text-secondary">
          Configure auditoriums, audio systems, supported projection formats, and seat links
        </p>
      </div>

      <AdminToolbar
        hasActiveFilters={Boolean(filters.theaterId)}
        onReset={resetFilters}
        createLabel="Add Screen"
        onCreate={openCreate}
      >
        <div className="w-full sm:w-64">
          <label htmlFor="screen-theater-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Filter by Theatre
          </label>
          <Select
            id="screen-theater-filter"
            value={filters.theaterId ?? ''}
            onChange={(e) => setFilter('theaterId', e.target.value)}
          >
            <option value="">All Theatres</option>
            {(theatersState.data?.content ?? []).map((t) => (
              <option key={t.id} value={t.id}>
                {t.name} ({t.cityName})
              </option>
            ))}
          </Select>
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Configured auditorium screens"
        columns={columns}
        rows={screensState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={screensState.loading}
        error={screensState.error}
        onRetry={screensState.refetch}
        page={screensState.data?.page ?? page}
        totalPages={screensState.data?.totalPages ?? 1}
        totalElements={screensState.data?.totalElements}
        onPageChange={setPage}
        renderActions={(row) => (
          <>
            <Link
              to={`/admin/seats?screenId=${row.id}`}
              className="rounded-lg border border-border-strong bg-surface px-2.5 py-1.5 text-xs font-semibold text-text-primary hover:bg-surface-subtle"
            >
              Manage Seats
            </Link>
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
        title={editing ? `Edit Screen — ${editing.name}` : 'Create Screen'}
        submitLabel={editing ? 'Save Changes' : 'Create Screen'}
        submitting={submitting}
        error={serverError}
        size="md"
      >
        <FormField
          label="Theatre"
          htmlFor="screen-theater"
          required
          error={mergedFieldErrors.theaterId}
        >
          <Select
            id="screen-theater"
            value={theaterId}
            onChange={(e) => setTheaterId(e.target.value)}
          >
            <option value="">Select a theatre</option>
            {(theatersState.data?.content ?? []).map((t) => (
              <option key={t.id} value={t.id}>
                {t.name} ({t.cityName})
              </option>
            ))}
          </Select>
        </FormField>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <FormField
            label="Screen Name"
            htmlFor="screen-name"
            required
            error={mergedFieldErrors.name}
          >
            <Input
              id="screen-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="e.g. Audi 1"
              maxLength={100}
              invalid={Boolean(mergedFieldErrors.name)}
            />
          </FormField>

          <FormField
            label="Sound System"
            htmlFor="screen-sound"
            error={mergedFieldErrors.soundType}
          >
            <Input
              id="screen-sound"
              value={soundType}
              onChange={(e) => setSoundType(e.target.value)}
              placeholder="e.g. Dolby Atmos"
              maxLength={64}
              invalid={Boolean(mergedFieldErrors.soundType)}
            />
          </FormField>
        </div>

        <MultiSelectChips
          legend="Supported Formats"
          required
          options={(formatsState.data ?? []).map((f) => ({
            id: f.id,
            label: f.code,
            sublabel: f.name,
          }))}
          selectedIds={formatIds}
          onChange={setFormatIds}
          error={mergedFieldErrors.formatIds}
          hint="Removing a format already used by shows on this screen is blocked (409 SCREEN_FORMAT_IN_USE)."
        />
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => !deleting && setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
        title="Delete Screen?"
        description={deleteTarget ? `Delete screen "${deleteTarget.name}"?` : ''}
        consequence="Blocked (409 Conflict) if seats or shows exist on this screen."
        confirmLabel="Delete Screen"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminScreensPage
