import { useCallback, useState } from 'react'
import {
  createAdminFormat,
  createAdminGenre,
  createAdminLanguage,
  deleteAdminFormat,
  deleteAdminGenre,
  deleteAdminLanguage,
  listAdminFormats,
  listAdminGenres,
  listAdminLanguages,
  updateAdminFormat,
  updateAdminGenre,
  updateAdminLanguage,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { Button } from '../../components/ui/Button'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Tabs, type TabItem } from '../../components/ui/Tabs'
import {
  AdminDataTable,
  AdminFormDialog,
  ConfirmDialog,
  formatAdminConflictMessage,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { ApiError, FormatDto, GenreDto, LanguageDto } from '../../types'

type MetadataTab = 'genres' | 'languages' | 'formats'

export function AdminMetadataPage() {
  const { showToast } = useToast()
  const [activeTab, setActiveTab] = useState<MetadataTab>('genres')

  const [formOpen, setFormOpen] = useState(false)
  const [editingGenre, setEditingGenre] = useState<GenreDto | null>(null)
  const [editingLanguage, setEditingLanguage] = useState<LanguageDto | null>(null)
  const [editingFormat, setEditingFormat] = useState<FormatDto | null>(null)

  const [codeValue, setCodeValue] = useState('')
  const [nameValue, setNameValue] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [deleteItem, setDeleteItem] = useState<{
    kind: MetadataTab
    id: number
    label: string
  } | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const genresState = useAsync(useCallback((s) => listAdminGenres(s), []), [])
  const languagesState = useAsync(useCallback((s) => listAdminLanguages(s), []), [])
  const formatsState = useAsync(useCallback((s) => listAdminFormats(s), []), [])

  const openCreate = (kind: MetadataTab) => {
    setActiveTab(kind)
    setEditingGenre(null)
    setEditingLanguage(null)
    setEditingFormat(null)
    setCodeValue('')
    setNameValue('')
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEditGenre = (genre: GenreDto) => {
    setActiveTab('genres')
    setEditingGenre(genre)
    setEditingLanguage(null)
    setEditingFormat(null)
    setCodeValue('')
    setNameValue(genre.name)
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEditLanguage = (lang: LanguageDto) => {
    setActiveTab('languages')
    setEditingGenre(null)
    setEditingLanguage(lang)
    setEditingFormat(null)
    setCodeValue(lang.code)
    setNameValue(lang.name)
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEditFormat = (format: FormatDto) => {
    setActiveTab('formats')
    setEditingGenre(null)
    setEditingLanguage(null)
    setEditingFormat(format)
    setCodeValue(format.code)
    setNameValue(format.name)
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
    const cleanName = nameValue.trim()
    const cleanCode = codeValue.trim().toUpperCase()

    if (!cleanName) errors.name = 'Name is required'
    else if (cleanName.length > 64) errors.name = 'Name must not exceed 64 characters'

    if (activeTab === 'languages') {
      if (!cleanCode) errors.code = 'Language code is required'
      else if (cleanCode.length > 16) errors.code = 'Language code must not exceed 16 characters'
    } else if (activeTab === 'formats') {
      if (!cleanCode) errors.code = 'Format code is required'
      else if (cleanCode.length > 24) errors.code = 'Format code must not exceed 24 characters'
    }

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      if (activeTab === 'genres') {
        if (editingGenre) {
          await updateAdminGenre(editingGenre.id, { name: cleanName })
          showToast({ title: 'Genre updated', description: cleanName, variant: 'success' })
        } else {
          await createAdminGenre({ name: cleanName })
          showToast({ title: 'Genre created', description: cleanName, variant: 'success' })
        }
        genresState.refetch()
      } else if (activeTab === 'languages') {
        if (editingLanguage) {
          await updateAdminLanguage(editingLanguage.id, { code: cleanCode, name: cleanName })
          showToast({
            title: 'Language updated',
            description: `${cleanCode} (${cleanName})`,
            variant: 'success',
          })
        } else {
          await createAdminLanguage({ code: cleanCode, name: cleanName })
          showToast({
            title: 'Language created',
            description: `${cleanCode} (${cleanName})`,
            variant: 'success',
          })
        }
        languagesState.refetch()
      } else {
        if (editingFormat) {
          await updateAdminFormat(editingFormat.id, { code: cleanCode, name: cleanName })
          showToast({
            title: 'Format updated',
            description: `${cleanCode} (${cleanName})`,
            variant: 'success',
          })
        } else {
          await createAdminFormat({ code: cleanCode, name: cleanName })
          showToast({
            title: 'Format created',
            description: `${cleanCode} (${cleanName})`,
            variant: 'success',
          })
        }
        formatsState.refetch()
      }
      setFormOpen(false)
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'lookup records') }
          : apiErr,
      )
    } finally {
      setSubmitting(false)
    }
  }

  const handleConfirmDelete = async () => {
    if (!deleteItem) return
    setDeleting(true)
    setDeleteError(null)
    try {
      if (deleteItem.kind === 'genres') {
        await deleteAdminGenre(deleteItem.id)
        genresState.refetch()
      } else if (deleteItem.kind === 'languages') {
        await deleteAdminLanguage(deleteItem.id)
        languagesState.refetch()
      } else {
        await deleteAdminFormat(deleteItem.id)
        formatsState.refetch()
      }
      showToast({
        title: 'Lookup deleted',
        description: deleteItem.label,
        variant: 'info',
      })
      setDeleteItem(null)
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(formatAdminConflictMessage(apiErr, 'movies, screens, or shows'))
    } finally {
      setDeleting(false)
    }
  }

  const genreCols: AdminColumn<GenreDto>[] = [
    {
      key: 'name',
      header: 'Genre Name',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => <span className="font-semibold">{row.name}</span>,
    },
    { key: 'id', header: 'ID', align: 'right', cell: (row) => row.id },
  ]

  const langCols: AdminColumn<LanguageDto>[] = [
    {
      key: 'code',
      header: 'Code',
      sortable: true,
      sortValue: (row) => row.code,
      cell: (row) => <span className="font-mono font-semibold">{row.code}</span>,
    },
    {
      key: 'name',
      header: 'Language',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => row.name,
    },
  ]

  const formatCols: AdminColumn<FormatDto>[] = [
    {
      key: 'code',
      header: 'Code',
      sortable: true,
      sortValue: (row) => row.code,
      cell: (row) => <span className="font-mono font-semibold">{row.code}</span>,
    },
    {
      key: 'name',
      header: 'Format Name',
      sortable: true,
      sortValue: (row) => row.name,
      cell: (row) => row.name,
    },
  ]

  const tabs: TabItem[] = [
    {
      id: 'genres',
      label: 'Genres',
      badge: genresState.data?.length,
      content: (
        <div className="space-y-3">
          <div className="flex justify-end">
            <Button variant="primary" onClick={() => openCreate('genres')}>
              Add Genre
            </Button>
          </div>
          <AdminDataTable
            caption="Movie genres"
            columns={genreCols}
            rows={genresState.data ?? []}
            getRowKey={(row) => row.id}
            loading={genresState.loading}
            error={genresState.error}
            onRetry={genresState.refetch}
            renderActions={(row) => (
              <>
                <Button size="sm" variant="secondary" onClick={() => openEditGenre(row)}>
                  Edit
                </Button>
                <Button
                  size="sm"
                  variant="danger"
                  onClick={() => {
                    setDeleteItem({ kind: 'genres', id: row.id, label: row.name })
                    setDeleteError(null)
                  }}
                >
                  Delete
                </Button>
              </>
            )}
          />
        </div>
      ),
    },
    {
      id: 'languages',
      label: 'Languages',
      badge: languagesState.data?.length,
      content: (
        <div className="space-y-3">
          <div className="flex justify-end">
            <Button variant="primary" onClick={() => openCreate('languages')}>
              Add Language
            </Button>
          </div>
          <AdminDataTable
            caption="Movie languages"
            columns={langCols}
            rows={languagesState.data ?? []}
            getRowKey={(row) => row.id}
            loading={languagesState.loading}
            error={languagesState.error}
            onRetry={languagesState.refetch}
            renderActions={(row) => (
              <>
                <Button size="sm" variant="secondary" onClick={() => openEditLanguage(row)}>
                  Edit
                </Button>
                <Button
                  size="sm"
                  variant="danger"
                  onClick={() => {
                    setDeleteItem({
                      kind: 'languages',
                      id: row.id,
                      label: `${row.code} — ${row.name}`,
                    })
                    setDeleteError(null)
                  }}
                >
                  Delete
                </Button>
              </>
            )}
          />
        </div>
      ),
    },
    {
      id: 'formats',
      label: 'Formats',
      badge: formatsState.data?.length,
      content: (
        <div className="space-y-3">
          <div className="flex justify-end">
            <Button variant="primary" onClick={() => openCreate('formats')}>
              Add Format
            </Button>
          </div>
          <AdminDataTable
            caption="Projection formats"
            columns={formatCols}
            rows={formatsState.data ?? []}
            getRowKey={(row) => row.id}
            loading={formatsState.loading}
            error={formatsState.error}
            onRetry={formatsState.refetch}
            renderActions={(row) => (
              <>
                <Button size="sm" variant="secondary" onClick={() => openEditFormat(row)}>
                  Edit
                </Button>
                <Button
                  size="sm"
                  variant="danger"
                  onClick={() => {
                    setDeleteItem({
                      kind: 'formats',
                      id: row.id,
                      label: `${row.code} — ${row.name}`,
                    })
                    setDeleteError(null)
                  }}
                >
                  Delete
                </Button>
              </>
            )}
          />
        </div>
      ),
    },
  ]

  const isEdit = Boolean(editingGenre || editingLanguage || editingFormat)
  const noun =
    activeTab === 'genres' ? 'Genre' : activeTab === 'languages' ? 'Language' : 'Format'

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">
          Genre, Language &amp; Format Management
        </h1>
        <p className="text-sm text-text-secondary">
          Maintain normalized lookup tables used across movies, screens, and shows
        </p>
      </div>

      <Tabs
        ariaLabel="Metadata lookup categories"
        items={tabs}
        activeId={activeTab}
        onChange={(next) => setActiveTab(next as MetadataTab)}
      />

      <AdminFormDialog
        open={formOpen}
        onClose={() => setFormOpen(false)}
        onSubmit={handleSubmit}
        title={`${isEdit ? 'Edit' : 'Add'} ${noun}`}
        submitLabel={isEdit ? 'Save Changes' : `Create ${noun}`}
        submitting={submitting}
        error={serverError}
        size="sm"
      >
        {(activeTab === 'languages' || activeTab === 'formats') && (
          <FormField
            label={`${noun} Code`}
            htmlFor="meta-code"
            required
            error={mergedFieldErrors.code}
            hint={activeTab === 'languages' ? 'e.g. HI, EN, TA' : 'e.g. 2D, 3D, IMAX, 4DX'}
          >
            <Input
              id="meta-code"
              value={codeValue}
              onChange={(e) => setCodeValue(e.target.value.toUpperCase())}
              maxLength={activeTab === 'languages' ? 16 : 24}
              invalid={Boolean(mergedFieldErrors.code)}
            />
          </FormField>
        )}

        <FormField label={`${noun} Name`} htmlFor="meta-name" required error={mergedFieldErrors.name}>
          <Input
            id="meta-name"
            value={nameValue}
            onChange={(e) => setNameValue(e.target.value)}
            maxLength={64}
            invalid={Boolean(mergedFieldErrors.name)}
          />
        </FormField>
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(deleteItem)}
        onClose={() => !deleting && setDeleteItem(null)}
        onConfirm={handleConfirmDelete}
        title="Delete Lookup Entry?"
        description={deleteItem ? `Delete "${deleteItem.label}"?` : ''}
        consequence="Deletion fails (409 Conflict) if any movies, screens, or shows still reference this entry."
        confirmLabel="Delete"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminMetadataPage
