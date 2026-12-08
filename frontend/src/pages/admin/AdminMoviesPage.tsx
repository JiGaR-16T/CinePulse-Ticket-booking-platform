import { useCallback, useState } from 'react'
import {
  createAdminMovie,
  deleteAdminMovie,
  listAdminFormats,
  listAdminGenres,
  listAdminLanguages,
  listAdminMovies,
  syncTmdbCatalog,
  updateAdminMovie,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { Button } from '../../components/ui/Button'
import { Toggle } from '../../components/ui/CheckboxRadioToggle'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  ConfirmDialog,
  ImageUrlField,
  MultiSelectChips,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  validateOptionalHttpUrl,
  type AdminColumn,
} from '../../features/admin'
import { MovieCastEditor, type EditableCastRow } from '../../features/admin/MovieCastEditor'
import { PosterImage } from '../../features/discovery/PosterImage'
import { useAsync } from '../../hooks/useAsync'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { AdminMovieDto, AdminMovieRequest, ApiError } from '../../types'

export function AdminMoviesPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { search: '' },
  })

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<AdminMovieDto | null>(null)

  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [durationMinutes, setDurationMinutes] = useState('120')
  const [certification, setCertification] = useState('UA')
  const [releaseDate, setReleaseDate] = useState('')
  const [posterUrl, setPosterUrl] = useState('')
  const [trailerUrl, setTrailerUrl] = useState('')
  const [isActive, setIsActive] = useState(true)
  const [genreIds, setGenreIds] = useState<number[]>([])
  const [languageIds, setLanguageIds] = useState<number[]>([])
  const [formatIds, setFormatIds] = useState<number[]>([])
  const [castRows, setCastRows] = useState<EditableCastRow[]>([])

  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [deleteTarget, setDeleteTarget] = useState<AdminMovieDto | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)
  const [syncingTmdb, setSyncingTmdb] = useState(false)

  const moviesState = useAsync(
    useCallback(
      (signal) =>
        listAdminMovies(
          { search: filters.search?.trim() || undefined, page, size },
          signal,
        ),
      [filters.search, page, size],
    ),
    [filters.search, page, size],
  )
  const genresState = useAsync(useCallback((s) => listAdminGenres(s), []), [])
  const languagesState = useAsync(useCallback((s) => listAdminLanguages(s), []), [])
  const formatsState = useAsync(useCallback((s) => listAdminFormats(s), []), [])

  const openCreate = () => {
    setEditing(null)
    setTitle('')
    setDescription('')
    setDurationMinutes('120')
    setCertification('UA')
    setReleaseDate(new Date().toISOString().slice(0, 10))
    setPosterUrl('')
    setTrailerUrl('')
    setIsActive(true)
    setGenreIds([])
    setLanguageIds([])
    setFormatIds([])
    setCastRows([])
    setServerError(null)
    setClientErrors({})
    setFormOpen(true)
  }

  const openEdit = (movie: AdminMovieDto) => {
    setEditing(movie)
    setTitle(movie.title)
    setDescription(movie.description ?? '')
    setDurationMinutes(String(movie.durationMinutes))
    setCertification(movie.certification ?? 'UA')
    setReleaseDate(movie.releaseDate)
    setPosterUrl(movie.posterUrl ?? '')
    setTrailerUrl(movie.trailerUrl ?? '')
    setIsActive(movie.isActive)
    setGenreIds(movie.genres.map((g) => g.id))
    setLanguageIds(movie.languages.map((l) => l.id))
    setFormatIds(movie.formats.map((f) => f.id))
    setCastRows(
      [...movie.cast]
        .sort((a, b) => a.displayOrder - b.displayOrder)
        .map((c, idx) => ({
          key: `cast-${c.id}-${idx}`,
          personName: c.personName,
          roleType: c.roleType,
          characterName: c.characterName ?? '',
        })),
    )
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
    const cleanTitle = title.trim()
    const parsedDuration = Number.parseInt(durationMinutes, 10)
    const posterErr = validateOptionalHttpUrl(posterUrl)
    const trailerErr = validateOptionalHttpUrl(trailerUrl)

    if (!cleanTitle) errors.title = 'Movie title is required'
    else if (cleanTitle.length > 255) errors.title = 'Title must not exceed 255 characters'
    if (!Number.isFinite(parsedDuration) || parsedDuration < 1 || parsedDuration > 600) {
      errors.durationMinutes = 'Duration must be between 1 and 600 minutes'
    }
    if (certification.trim().length > 16) {
      errors.certification = 'Certification must not exceed 16 characters'
    }
    if (!releaseDate) errors.releaseDate = 'Release date is required'
    if (posterErr) errors.posterUrl = posterErr
    if (trailerErr) errors.trailerUrl = trailerErr
    if (genreIds.length === 0) errors.genreIds = 'Select at least one genre'
    if (languageIds.length === 0) errors.languageIds = 'Select at least one language'
    if (formatIds.length === 0) errors.formatIds = 'Select at least one format'

    for (const row of castRows) {
      if (!row.personName.trim()) {
        errors.cast = 'Every cast row requires a non-empty person name'
        break
      }
    }

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      const payload: AdminMovieRequest = {
        title: cleanTitle,
        description: description.trim() || null,
        durationMinutes: parsedDuration,
        certification: certification.trim() || null,
        releaseDate,
        posterUrl: posterUrl.trim() || null,
        trailerUrl: trailerUrl.trim() || null,
        isActive,
        genreIds,
        languageIds,
        formatIds,
        cast: castRows.map((row, idx) => ({
          personName: row.personName.trim(),
          roleType: row.roleType,
          characterName: row.characterName.trim() || null,
          displayOrder: idx + 1,
        })),
      }
      if (editing) {
        const updated = await updateAdminMovie(editing.id, payload)
        showToast({ title: 'Movie updated', description: updated.title, variant: 'success' })
      } else {
        const created = await createAdminMovie(payload)
        showToast({ title: 'Movie created', description: created.title, variant: 'success' })
      }
      setFormOpen(false)
      moviesState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'movies') }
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
      await deleteAdminMovie(deleteTarget.id)
      showToast({
        title: 'Movie deleted',
        description: deleteTarget.title,
        variant: 'info',
      })
      setDeleteTarget(null)
      moviesState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setDeleteError(formatAdminConflictMessage(apiErr, 'shows or bookings'))
    } finally {
      setDeleting(false)
    }
  }

  const columns: AdminColumn<AdminMovieDto>[] = [
    {
      key: 'movie',
      header: 'Movie',
      sortable: true,
      sortValue: (row) => row.title,
      cell: (row) => (
        <div className="flex min-w-[200px] items-center gap-3">
          <PosterImage
            src={row.posterUrl}
            title={row.title}
            className="h-12 w-8 shrink-0 rounded"
          />
          <div className="min-w-0">
            <p className="truncate font-semibold text-text-primary">{row.title}</p>
            <p className="text-xs text-text-secondary">
              {row.certification || 'UA'} · {row.durationMinutes} min · {row.releaseDate}
            </p>
          </div>
        </div>
      ),
    },
    {
      key: 'lookups',
      header: 'Genres / Langs / Formats',
      cell: (row) => (
        <div className="max-w-xs space-y-0.5 text-xs text-text-secondary">
          <p className="truncate">{row.genres.map((g) => g.name).join(', ') || '—'}</p>
          <p className="truncate">
            {row.languages.map((l) => l.code).join(', ')} ·{' '}
            {row.formats.map((f) => f.code).join(', ')}
          </p>
        </div>
      ),
    },
    {
      key: 'cast',
      header: 'Cast',
      align: 'right',
      cell: (row) => <span className="text-xs text-text-secondary">{row.cast.length}</span>,
    },
    {
      key: 'status',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.isActive,
      cell: (row) => <StatusBadge active={row.isActive} />,
    },
  ]

  const handleSyncTmdb = async () => {
    setSyncingTmdb(true)
    try {
      const res = await syncTmdbCatalog({ category: 'now_playing', limit: 10 })
      showToast({
        title: res.configured ? 'TMDB Sync Complete' : 'TMDB Fallback Mode',
        description: res.message,
        variant: res.configured ? 'success' : 'info',
      })
      if (res.processed > 0) {
        moviesState.refetch()
      }
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({
        title: 'TMDB Sync Failed',
        description: apiErr.detail,
        variant: 'danger',
      })
    } finally {
      setSyncingTmdb(false)
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-display text-2xl font-bold text-text-primary">Movie Management</h1>
          <p className="text-sm text-text-secondary">
            Manage film metadata, genre/language/format links, and ordered cast entries
          </p>
        </div>
        <Button
          type="button"
          variant="secondary"
          size="sm"
          loading={syncingTmdb}
          onClick={() => void handleSyncTmdb()}
        >
          Sync TMDB Posters
        </Button>
      </div>

      <AdminToolbar
        search={filters.search ?? ''}
        onSearchChange={(val) => setFilter('search', val)}
        searchPlaceholder="Search movie title…"
        searchLabel="Search movies"
        hasActiveFilters={Boolean(filters.search)}
        onReset={resetFilters}
        createLabel="Add Movie"
        onCreate={openCreate}
      />

      <AdminDataTable
        caption="Movie catalog"
        columns={columns}
        rows={moviesState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={moviesState.loading}
        error={moviesState.error}
        onRetry={moviesState.refetch}
        page={moviesState.data?.page ?? page}
        totalPages={moviesState.data?.totalPages ?? 1}
        totalElements={moviesState.data?.totalElements}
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
        title={editing ? `Edit Movie — ${editing.title}` : 'Create Movie'}
        submitLabel={editing ? 'Save Changes' : 'Create Movie'}
        submitting={submitting}
        error={serverError}
        size="lg"
      >
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <FormField label="Title" htmlFor="movie-title" required error={mergedFieldErrors.title}>
            <Input
              id="movie-title"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              maxLength={255}
              invalid={Boolean(mergedFieldErrors.title)}
            />
          </FormField>

          <FormField
            label="Release Date"
            htmlFor="movie-release"
            required
            error={mergedFieldErrors.releaseDate}
          >
            <Input
              id="movie-release"
              type="date"
              value={releaseDate}
              onChange={(e) => setReleaseDate(e.target.value)}
              invalid={Boolean(mergedFieldErrors.releaseDate)}
            />
          </FormField>

          <FormField
            label="Duration (minutes)"
            htmlFor="movie-duration"
            required
            error={mergedFieldErrors.durationMinutes}
          >
            <Input
              id="movie-duration"
              type="number"
              min={1}
              max={600}
              value={durationMinutes}
              onChange={(e) => setDurationMinutes(e.target.value)}
              invalid={Boolean(mergedFieldErrors.durationMinutes)}
            />
          </FormField>

          <FormField
            label="Certification"
            htmlFor="movie-cert"
            error={mergedFieldErrors.certification}
            hint="e.g. U, UA, UA 13+, A"
          >
            <Input
              id="movie-cert"
              value={certification}
              onChange={(e) => setCertification(e.target.value)}
              maxLength={16}
              invalid={Boolean(mergedFieldErrors.certification)}
            />
          </FormField>
        </div>

        <FormField label="Description" htmlFor="movie-desc">
          <textarea
            id="movie-desc"
            rows={3}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className="block w-full rounded-lg border border-border-strong bg-surface px-3 py-2 text-sm text-text-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-crimson"
          />
        </FormField>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <ImageUrlField
            label="Poster URL"
            value={posterUrl}
            onChange={setPosterUrl}
            error={mergedFieldErrors.posterUrl}
            previewTitle={`${title || 'Movie'} poster preview`}
          />

          <FormField
            label="Trailer URL"
            htmlFor="movie-trailer"
            error={mergedFieldErrors.trailerUrl}
            hint="Optional http:// or https:// URL"
          >
            <Input
              id="movie-trailer"
              type="url"
              value={trailerUrl}
              onChange={(e) => setTrailerUrl(e.target.value)}
              placeholder="https://..."
              invalid={Boolean(mergedFieldErrors.trailerUrl)}
            />
          </FormField>
        </div>

        <MultiSelectChips
          legend="Genres"
          required
          options={(genresState.data ?? []).map((g) => ({ id: g.id, label: g.name }))}
          selectedIds={genreIds}
          onChange={setGenreIds}
          error={mergedFieldErrors.genreIds}
        />

        <MultiSelectChips
          legend="Languages"
          required
          options={(languagesState.data ?? []).map((l) => ({
            id: l.id,
            label: l.name,
            sublabel: l.code,
          }))}
          selectedIds={languageIds}
          onChange={setLanguageIds}
          error={mergedFieldErrors.languageIds}
        />

        <MultiSelectChips
          legend="Formats"
          required
          options={(formatsState.data ?? []).map((f) => ({
            id: f.id,
            label: f.code,
            sublabel: f.name,
          }))}
          selectedIds={formatIds}
          onChange={setFormatIds}
          error={mergedFieldErrors.formatIds}
        />

        <MovieCastEditor
          rows={castRows}
          onChange={setCastRows}
          error={mergedFieldErrors.cast}
        />

        <Toggle
          id="movie-active"
          checked={isActive}
          onChange={setIsActive}
          label="Movie is Active in catalog"
        />
      </AdminFormDialog>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => !deleting && setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
        title="Delete Movie?"
        description={
          deleteTarget
            ? `Permanently delete "${deleteTarget.title}"?`
            : ''
        }
        consequence="Hard delete is blocked (409 Conflict) if shows exist; deactivate the movie via Edit instead."
        confirmLabel="Delete Movie"
        loading={deleting}
        error={deleteError}
      />
    </div>
  )
}

export default AdminMoviesPage
