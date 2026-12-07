import { useCallback, useMemo, useState } from 'react'
import {
  cancelAdminShow,
  createAdminShow,
  listAdminMovies,
  listAdminScreens,
  listAdminSeatCategories,
  listAdminShows,
  listAdminTheaters,
} from '../../api'
import { useToast } from '../../app/toast-context'
import { Price } from '../../components/common/Price'
import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Button } from '../../components/ui/Button'
import { Select } from '../../components/ui/Select'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  ConfirmDialog,
  KeyValueList,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type { AdminShowDto, ApiError, ShowCancelResponse, ShowStatus } from '../../types'

function addMinutesToLocalInput(localInput: string, addMinutes: number): string | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(localInput.trim())
  if (!match) return null
  const [, y, m, d, hh, mm] = match
  const ms = Date.UTC(
    Number.parseInt(y, 10),
    Number.parseInt(m, 10) - 1,
    Number.parseInt(d, 10),
    Number.parseInt(hh, 10),
    Number.parseInt(mm, 10) + addMinutes,
  )
  const dt = new Date(ms)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${dt.getUTCFullYear()}-${pad(dt.getUTCMonth() + 1)}-${pad(dt.getUTCDate())} ${pad(dt.getUTCHours())}:${pad(dt.getUTCMinutes())}`
}

export function AdminShowsPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { movieId: '', theaterId: '', screenId: '', status: '', from: '', to: '' },
  })

  const [createOpen, setCreateOpen] = useState(false)
  const [movieId, setMovieId] = useState('')
  const [theaterId, setTheaterId] = useState('')
  const [screenId, setScreenId] = useState('')
  const [languageId, setLanguageId] = useState('')
  const [formatId, setFormatId] = useState('')
  const [startAtLocalInput, setStartAtLocalInput] = useState('')
  const [bufferMinutes, setBufferMinutes] = useState('20')
  const [basePrice, setBasePrice] = useState('250.00')
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const [createdShow, setCreatedShow] = useState<AdminShowDto | null>(null)
  const [cancelTarget, setCancelTarget] = useState<AdminShowDto | null>(null)
  const [cancellingShow, setCancellingShow] = useState(false)
  const [cancelShowError, setCancelShowError] = useState<string | null>(null)
  const [cancelSummary, setCancelSummary] = useState<ShowCancelResponse | null>(null)

  const moviesState = useAsync(
    useCallback((signal) => listAdminMovies({ page: 0, size: 50 }, signal), []),
    [],
  )
  const theatersState = useAsync(
    useCallback((signal) => listAdminTheaters({ page: 0, size: 50 }, signal), []),
    [],
  )
  const screensState = useAsync(
    useCallback((signal) => listAdminScreens({ page: 0, size: 50 }, signal), []),
    [],
  )
  const categoriesState = useAsync(
    useCallback((signal) => listAdminSeatCategories(signal), []),
    [],
  )

  const showsState = useAsync(
    useCallback(
      (signal) =>
        listAdminShows(
          {
            movieId: filters.movieId ? Number.parseInt(filters.movieId, 10) : undefined,
            theaterId: filters.theaterId ? Number.parseInt(filters.theaterId, 10) : undefined,
            screenId: filters.screenId ? Number.parseInt(filters.screenId, 10) : undefined,
            status: (filters.status as ShowStatus) || undefined,
            from: filters.from ? `${filters.from}T00:00:00Z` : undefined,
            to: filters.to ? `${filters.to}T23:59:59Z` : undefined,
            page,
            size,
          },
          signal,
        ),
      [
        filters.from,
        filters.movieId,
        filters.screenId,
        filters.status,
        filters.theaterId,
        filters.to,
        page,
        size,
      ],
    ),
    [
      filters.from,
      filters.movieId,
      filters.screenId,
      filters.status,
      filters.theaterId,
      filters.to,
      page,
      size,
    ],
  )

  const allMovies = useMemo(() => moviesState.data?.content ?? [], [moviesState.data?.content])
  const allTheaters = useMemo(
    () => theatersState.data?.content ?? [],
    [theatersState.data?.content],
  )
  const allScreens = useMemo(() => screensState.data?.content ?? [], [screensState.data?.content])

  const selectedMovie = useMemo(
    () => allMovies.find((m) => String(m.id) === movieId) ?? null,
    [allMovies, movieId],
  )
  const selectedTheater = useMemo(
    () => allTheaters.find((t) => String(t.id) === theaterId) ?? null,
    [allTheaters, theaterId],
  )
  const theaterScreens = useMemo(
    () =>
      theaterId ? allScreens.filter((s) => String(s.theaterId) === theaterId) : allScreens,
    [allScreens, theaterId],
  )
  const selectedScreen = useMemo(
    () => allScreens.find((s) => String(s.id) === screenId) ?? null,
    [allScreens, screenId],
  )

  const compatibleLanguages = useMemo(
    () => selectedMovie?.languages ?? [],
    [selectedMovie],
  )
  const compatibleFormats = useMemo(() => {
    if (!selectedMovie || !selectedScreen) return []
    const screenFmtIds = new Set(selectedScreen.formats.map((f) => f.id))
    return selectedMovie.formats.filter((f) => screenFmtIds.has(f.id))
  }, [selectedMovie, selectedScreen])

  const openCreate = () => {
    const firstActiveMovie = allMovies.find((m) => m.isActive) ?? allMovies[0]
    const firstActiveTheater = allTheaters.find((t) => t.isActive) ?? allTheaters[0]
    const matchingScreens = firstActiveTheater
      ? allScreens.filter((s) => s.theaterId === firstActiveTheater.id)
      : allScreens
    const firstScreen = matchingScreens[0]

    setMovieId(firstActiveMovie ? String(firstActiveMovie.id) : '')
    setTheaterId(firstActiveTheater ? String(firstActiveTheater.id) : '')
    setScreenId(firstScreen ? String(firstScreen.id) : '')

    const initialLang = firstActiveMovie?.languages?.[0]?.id
    setLanguageId(initialLang ? String(initialLang) : '')

    if (firstActiveMovie && firstScreen) {
      const screenSet = new Set(firstScreen.formats.map((f) => f.id))
      const firstCompat = firstActiveMovie.formats.find((f) => screenSet.has(f.id))
      setFormatId(firstCompat ? String(firstCompat.id) : '')
    } else {
      setFormatId('')
    }

    setStartAtLocalInput('')
    setBufferMinutes('20')
    setBasePrice('250.00')
    setServerError(null)
    setClientErrors({})
    setCreateOpen(true)
  }

  const handleMovieChange = (nextMovieId: string) => {
    setMovieId(nextMovieId)
    const nextMovie = allMovies.find((m) => String(m.id) === nextMovieId) ?? null
    setLanguageId(nextMovie?.languages?.[0]?.id ? String(nextMovie.languages[0].id) : '')
    if (nextMovie && selectedScreen) {
      const screenSet = new Set(selectedScreen.formats.map((f) => f.id))
      const compat = nextMovie.formats.find((f) => screenSet.has(f.id))
      setFormatId(compat ? String(compat.id) : '')
    } else {
      setFormatId('')
    }
  }

  const handleTheaterChange = (nextTheaterId: string) => {
    setTheaterId(nextTheaterId)
    const firstScreen = allScreens.find((s) => String(s.theaterId) === nextTheaterId) ?? null
    setScreenId(firstScreen ? String(firstScreen.id) : '')
    if (selectedMovie && firstScreen) {
      const screenSet = new Set(firstScreen.formats.map((f) => f.id))
      const compat = selectedMovie.formats.find((f) => screenSet.has(f.id))
      setFormatId(compat ? String(compat.id) : '')
    } else {
      setFormatId('')
    }
  }

  const handleScreenChange = (nextScreenId: string) => {
    setScreenId(nextScreenId)
    const nextScreen = allScreens.find((s) => String(s.id) === nextScreenId) ?? null
    if (selectedMovie && nextScreen) {
      const screenSet = new Set(nextScreen.formats.map((f) => f.id))
      const compat = selectedMovie.formats.find((f) => screenSet.has(f.id))
      setFormatId(compat ? String(compat.id) : '')
    } else {
      setFormatId('')
    }
  }

  const timePreview = useMemo(() => {
    if (!startAtLocalInput || !selectedMovie) return null
    const buf = Number.parseInt(bufferMinutes, 10)
    const safeBuf = Number.isFinite(buf) && buf >= 0 ? buf : 20
    const endLocal = addMinutesToLocalInput(startAtLocalInput, selectedMovie.durationMinutes)
    const cleaningLocal = addMinutesToLocalInput(
      startAtLocalInput,
      selectedMovie.durationMinutes + safeBuf,
    )
    if (!endLocal || !cleaningLocal) return null
    return { endLocal, cleaningLocal }
  }, [bufferMinutes, selectedMovie, startAtLocalInput])

  const priceEstimates = useMemo(() => {
    const parsed = Number(basePrice)
    if (!Number.isFinite(parsed) || parsed <= 0) return []
    return (categoriesState.data ?? []).map((cat) => ({
      id: cat.id,
      name: cat.name,
      estimate: Math.round(parsed * cat.defaultMultiplier * 100) / 100,
    }))
  }, [basePrice, categoriesState.data])

  const mergedFieldErrors = {
    ...(serverError ? fieldErrors(serverError) : {}),
    ...clientErrors,
  }

  const handleSubmit = async () => {
    const errors: Record<string, string> = {}
    const parsedMovieId = Number.parseInt(movieId, 10)
    const parsedScreenId = Number.parseInt(screenId, 10)
    const parsedLangId = Number.parseInt(languageId, 10)
    const parsedFmtId = Number.parseInt(formatId, 10)
    const parsedBuffer = Number.parseInt(bufferMinutes, 10)
    const parsedBase = Number(basePrice)

    if (!Number.isFinite(parsedMovieId) || parsedMovieId <= 0) errors.movieId = 'Select a movie'
    if (!Number.isFinite(parsedScreenId) || parsedScreenId <= 0) errors.screenId = 'Select a screen'
    if (!Number.isFinite(parsedLangId) || parsedLangId <= 0) {
      errors.languageId = 'Select a compatible language'
    }
    if (!Number.isFinite(parsedFmtId) || parsedFmtId <= 0) {
      errors.formatId = 'Select a compatible projection format'
    }
    if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?$/.test(startAtLocalInput.trim())) {
      errors.startAt = 'Enter start date and time in the theatre timezone'
    }
    if (!Number.isFinite(parsedBuffer) || parsedBuffer < 0 || parsedBuffer > 180) {
      errors.bufferMinutes = 'Buffer must be between 0 and 180 minutes'
    }
    if (!Number.isFinite(parsedBase) || parsedBase <= 0) {
      errors.basePrice = 'Base price must be greater than zero'
    }

    if (Object.keys(errors).length > 0) {
      setClientErrors(errors)
      return
    }

    const normalizedStartAt =
      startAtLocalInput.trim().length === 16
        ? `${startAtLocalInput.trim()}:00`
        : startAtLocalInput.trim()

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)
    try {
      const created = await createAdminShow({
        movieId: parsedMovieId,
        screenId: parsedScreenId,
        languageId: parsedLangId,
        formatId: parsedFmtId,
        startAt: normalizedStartAt,
        bufferMinutes: parsedBuffer,
        basePrice: Math.round(parsedBase * 100) / 100,
      })
      showToast({
        title: 'Show scheduled',
        description: `${created.movie.title} at ${created.theater.name}`,
        variant: 'success',
      })
      setCreateOpen(false)
      setCreatedShow(created)
      showsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(
        apiErr.status === 409
          ? { ...apiErr, detail: formatAdminConflictMessage(apiErr, 'shows') }
          : apiErr,
      )
    } finally {
      setSubmitting(false)
    }
  }

  const executeCancelShow = async (showId: number) => {
    setCancellingShow(true)
    setCancelShowError(null)
    try {
      const result = await cancelAdminShow(showId)
      setCancelTarget(null)
      setCancelSummary(result)
      showToast({
        title: `Show #${result.showId} cancelled`,
        description: `Cancelled ${result.cancelledBookings} booking(s), refunded ${result.refundedBookings}`,
        variant: result.failures.length > 0 ? 'warning' : 'success',
      })
      showsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setCancelShowError(formatAdminConflictMessage(apiErr, 'show'))
    } finally {
      setCancellingShow(false)
    }
  }

  const columns: AdminColumn<AdminShowDto>[] = [
    {
      key: 'movie',
      header: 'Movie',
      sortable: true,
      sortValue: (row) => row.movie.title,
      cell: (row) => (
        <div className="min-w-[170px]">
          <p className="font-semibold text-text-primary">{row.movie.title}</p>
          <p className="text-xs text-text-secondary">
            {row.format.code} · {row.language.name}
          </p>
        </div>
      ),
    },
    {
      key: 'venue',
      header: 'Theatre & Screen',
      cell: (row) => (
        <div className="min-w-[160px] text-xs">
          <p className="font-medium text-text-primary">{row.theater.name}</p>
          <p className="text-text-secondary">
            {row.screen.name} · <span className="font-mono">{row.theater.timezone}</span>
          </p>
        </div>
      ),
    },
    {
      key: 'timing',
      header: 'Start Time (Local & UTC)',
      sortable: true,
      sortValue: (row) => row.startAtUtc,
      cell: (row) => (
        <div className="min-w-[180px] text-xs">
          <p className="font-semibold text-text-primary">
            Local: {formatUtcInstant(row.startAtLocal, row.theater.timezone)}
          </p>
          <p className="text-text-muted">UTC: {formatUtcInstant(row.startAtUtc, 'UTC')}</p>
        </div>
      ),
    },
    {
      key: 'seats',
      header: 'Seat Inventory',
      cell: (row) => (
        <div className="text-xs">
          <p className="font-semibold text-text-primary">
            {row.availableSeats} avail / {row.totalSeats}
          </p>
          <p className="text-text-secondary">
            {row.heldSeats} held · {row.bookedSeats} booked
          </p>
        </div>
      ),
    },
    {
      key: 'price',
      header: 'Base Price',
      align: 'right',
      sortable: true,
      sortValue: (row) => row.basePrice,
      cell: (row) => <Price amount={row.basePrice} />,
    },
    {
      key: 'status',
      header: 'Status',
      sortable: true,
      sortValue: (row) => row.status,
      cell: (row) => <StatusBadge status={row.status} />,
    },
  ]

  const hasActiveFilters = Boolean(
    filters.movieId ||
      filters.theaterId ||
      filters.screenId ||
      filters.status ||
      filters.from ||
      filters.to,
  )

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">Show Scheduling &amp; Pricing</h1>
        <p className="text-sm text-text-secondary">
          Schedule conflict-free shows in each theatre&apos;s timezone and initialize frozen seat prices
        </p>
      </div>

      <AdminToolbar
        hasActiveFilters={hasActiveFilters}
        onReset={resetFilters}
        createLabel="Schedule Show"
        onCreate={openCreate}
      >
        <div className="w-full sm:w-44">
          <label htmlFor="shows-movie-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Movie
          </label>
          <Select
            id="shows-movie-filter"
            value={filters.movieId ?? ''}
            onChange={(e) => setFilter('movieId', e.target.value)}
          >
            <option value="">All Movies</option>
            {allMovies.map((m) => (
              <option key={m.id} value={m.id}>
                {m.title}
              </option>
            ))}
          </Select>
        </div>

        <div className="w-full sm:w-44">
          <label htmlFor="shows-theater-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Theatre
          </label>
          <Select
            id="shows-theater-filter"
            value={filters.theaterId ?? ''}
            onChange={(e) => setFilter('theaterId', e.target.value)}
          >
            <option value="">All Theatres</option>
            {allTheaters.map((t) => (
              <option key={t.id} value={t.id}>
                {t.name}
              </option>
            ))}
          </Select>
        </div>

        <div className="w-full sm:w-40">
          <label htmlFor="shows-screen-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Screen
          </label>
          <Select
            id="shows-screen-filter"
            value={filters.screenId ?? ''}
            onChange={(e) => setFilter('screenId', e.target.value)}
          >
            <option value="">All Screens</option>
            {allScreens.map((sc) => (
              <option key={sc.id} value={sc.id}>
                {sc.theaterName} — {sc.name}
              </option>
            ))}
          </Select>
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="shows-status-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Status
          </label>
          <Select
            id="shows-status-filter"
            value={filters.status ?? ''}
            onChange={(e) => setFilter('status', e.target.value)}
          >
            <option value="">All Statuses</option>
            <option value="SCHEDULED">SCHEDULED</option>
            <option value="CANCELLED">CANCELLED</option>
            <option value="COMPLETED">COMPLETED</option>
          </Select>
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="shows-from-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            From (UTC Date)
          </label>
          <Input
            id="shows-from-filter"
            type="date"
            value={filters.from ?? ''}
            onChange={(e) => setFilter('from', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="shows-to-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            To (UTC Date)
          </label>
          <Input
            id="shows-to-filter"
            type="date"
            value={filters.to ?? ''}
            onChange={(e) => setFilter('to', e.target.value)}
          />
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Scheduled shows and seat availability"
        columns={columns}
        rows={showsState.data?.content ?? []}
        getRowKey={(row) => row.id}
        loading={showsState.loading}
        error={showsState.error}
        onRetry={showsState.refetch}
        page={showsState.data?.page ?? page}
        totalPages={showsState.data?.totalPages ?? 1}
        totalElements={showsState.data?.totalElements}
        onPageChange={setPage}
        renderActions={(row) =>
          row.status === 'SCHEDULED' ? (
            <Button
              size="sm"
              variant="danger"
              onClick={() => {
                setCancelTarget(row)
                setCancelShowError(null)
              }}
            >
              Cancel Show
            </Button>
          ) : (
            <span className="text-xs text-text-muted">—</span>
          )
        }
      />

      <AdminFormDialog
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        onSubmit={handleSubmit}
        title="Schedule New Show"
        submitLabel="Create Show"
        submitting={submitting}
        error={serverError}
        size="lg"
      >
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <FormField label="Movie" htmlFor="show-movie" required error={mergedFieldErrors.movieId}>
            <Select
              id="show-movie"
              value={movieId}
              onChange={(e) => handleMovieChange(e.target.value)}
            >
              <option value="">Select movie</option>
              {allMovies.map((m) => (
                <option key={m.id} value={m.id}>
                  {m.title} ({m.durationMinutes} min){m.isActive ? '' : ' [Inactive]'}
                </option>
              ))}
            </Select>
          </FormField>

          <FormField label="Theatre" htmlFor="show-theater" required>
            <Select
              id="show-theater"
              value={theaterId}
              onChange={(e) => handleTheaterChange(e.target.value)}
            >
              <option value="">Select theatre</option>
              {allTheaters.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.name} ({t.timezone}){t.isActive ? '' : ' [Inactive]'}
                </option>
              ))}
            </Select>
          </FormField>

          <FormField
            label="Screen"
            htmlFor="show-screen"
            required
            error={mergedFieldErrors.screenId}
          >
            <Select
              id="show-screen"
              value={screenId}
              onChange={(e) => handleScreenChange(e.target.value)}
            >
              <option value="">Select screen</option>
              {theaterScreens.map((sc) => (
                <option key={sc.id} value={sc.id}>
                  {sc.name} ({sc.totalSeats} seats)
                </option>
              ))}
            </Select>
          </FormField>

          <FormField
            label="Language (Movie Supported)"
            htmlFor="show-language"
            required
            error={mergedFieldErrors.languageId}
          >
            <Select
              id="show-language"
              value={languageId}
              onChange={(e) => setLanguageId(e.target.value)}
            >
              <option value="">Select compatible language</option>
              {compatibleLanguages.map((l) => (
                <option key={l.id} value={l.id}>
                  {l.name} ({l.code})
                </option>
              ))}
            </Select>
          </FormField>

          <FormField
            label="Projection Format (Movie & Screen Compatible)"
            htmlFor="show-format"
            required
            error={mergedFieldErrors.formatId}
          >
            <Select
              id="show-format"
              value={formatId}
              onChange={(e) => setFormatId(e.target.value)}
            >
              <option value="">Select compatible format</option>
              {compatibleFormats.map((f) => (
                <option key={f.id} value={f.id}>
                  {f.code} — {f.name}
                </option>
              ))}
            </Select>
          </FormField>

          <FormField
            label={`Start Date & Time (${selectedTheater?.timezone ?? 'Theatre Timezone'})`}
            htmlFor="show-start-local"
            required
            error={mergedFieldErrors.startAt}
            hint={`Evaluated in theatre timezone: ${selectedTheater?.timezone ?? 'select a theatre'}`}
          >
            <Input
              id="show-start-local"
              type="datetime-local"
              value={startAtLocalInput}
              onChange={(e) => setStartAtLocalInput(e.target.value)}
              invalid={Boolean(mergedFieldErrors.startAt)}
            />
          </FormField>

          <FormField
            label="Cleaning Buffer (minutes)"
            htmlFor="show-buffer"
            required
            error={mergedFieldErrors.bufferMinutes}
          >
            <Input
              id="show-buffer"
              type="number"
              min={0}
              max={180}
              value={bufferMinutes}
              onChange={(e) => setBufferMinutes(e.target.value)}
              invalid={Boolean(mergedFieldErrors.bufferMinutes)}
            />
          </FormField>

          <FormField
            label="Base Ticket Price (INR)"
            htmlFor="show-base-price"
            required
            error={mergedFieldErrors.basePrice}
          >
            <Input
              id="show-base-price"
              type="number"
              step="0.01"
              min="1"
              value={basePrice}
              onChange={(e) => setBasePrice(e.target.value)}
              invalid={Boolean(mergedFieldErrors.basePrice)}
            />
          </FormField>
        </div>

        {selectedMovie && selectedScreen && compatibleFormats.length === 0 && (
          <p
            role="alert"
            className="rounded-lg border border-warning/30 bg-warning-bg px-3 py-2 text-xs font-semibold text-warning"
          >
            No compatible projection formats exist between {selectedMovie.title} and{' '}
            {selectedScreen.name}. Update movie or screen formats first.
          </p>
        )}

        {timePreview && (
          <Card className="bg-canvas/60 p-3 text-xs">
            <p className="font-semibold text-text-primary">
              Informational Schedule Preview ({selectedTheater?.timezone ?? 'Local'})
            </p>
            <p className="mt-1 text-text-secondary">
              Estimated Show End: <span className="font-mono">{timePreview.endLocal}</span> ·
              Estimated Cleaning End:{' '}
              <span className="font-mono">{timePreview.cleaningLocal}</span>
            </p>
          </Card>
        )}

        {priceEstimates.length > 0 && (
          <Card className="bg-canvas/60 p-3 text-xs">
            <p className="font-semibold text-text-primary">
              Per-Category Price Estimate (informational; authoritative prices freeze at creation)
            </p>
            <div className="mt-2 flex flex-wrap gap-2">
              {priceEstimates.map((item) => (
                <Badge key={item.id} variant="neutral">
                  {item.name}: {formatInr(item.estimate)} (estimate)
                </Badge>
              ))}
            </div>
          </Card>
        )}
      </AdminFormDialog>

      <Modal
        open={Boolean(createdShow)}
        onClose={() => setCreatedShow(null)}
        title="Show Scheduled Successfully"
        size="md"
        footer={
          <Button variant="primary" onClick={() => setCreatedShow(null)}>
            Done
          </Button>
        }
      >
        {createdShow && (
          <div className="space-y-4">
            <KeyValueList
              items={[
                { label: 'Movie', value: createdShow.movie.title },
                {
                  label: 'Theatre & Screen',
                  value: `${createdShow.theater.name} — ${createdShow.screen.name}`,
                },
                {
                  label: `Start (${createdShow.theater.timezone})`,
                  value: formatUtcInstant(createdShow.startAtLocal, createdShow.theater.timezone),
                },
                {
                  label: 'Start (UTC)',
                  value: formatUtcInstant(createdShow.startAtUtc, 'UTC'),
                },
                {
                  label: 'Cleaning End (UTC)',
                  value: formatUtcInstant(createdShow.cleaningEndAt, 'UTC'),
                },
                { label: 'Active Seats Initialized', value: String(createdShow.totalSeats) },
              ]}
            />

            <div className="space-y-2">
              <p className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                Authoritative Frozen Tier Prices
              </p>
              {createdShow.tierPrices.length === 0 ? (
                <p className="text-xs text-text-muted">No active seats materialized on this screen.</p>
              ) : (
                <div className="flex flex-wrap gap-2">
                  {createdShow.tierPrices.map((tier) => (
                    <Badge key={tier.category} variant="success">
                      {tier.category}: {formatInr(tier.minimumPrice)}
                    </Badge>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}
      </Modal>

      <ConfirmDialog
        open={Boolean(cancelTarget)}
        onClose={() => !cancellingShow && setCancelTarget(null)}
        onConfirm={() => {
          if (cancelTarget) {
            void executeCancelShow(cancelTarget.id)
          }
        }}
        title={cancelTarget ? `Cancel Show — ${cancelTarget.movie.title}?` : 'Cancel Show?'}
        description={
          cancelTarget
            ? `Cancel show at ${cancelTarget.theater.name} (${cancelTarget.screen.name}) starting ${formatUtcInstant(cancelTarget.startAtUtc, 'UTC')}?`
            : ''
        }
        consequence="All active HOLD and CONFIRMED bookings for this show will be cancelled, tickets voided, seats released, and confirmed paid bookings refunded in full (MOCK)."
        confirmLabel="Cancel Show & Refund Bookings"
        variant="danger"
        loading={cancellingShow}
        error={cancelShowError}
      />

      <Modal
        open={Boolean(cancelSummary)}
        onClose={() => setCancelSummary(null)}
        title={cancelSummary ? `Show #${cancelSummary.showId} Cancellation Result` : 'Cancellation Result'}
        size="md"
        footer={
          <>
            {cancelSummary && cancelSummary.failures.length > 0 && (
              <Button
                variant="primary"
                loading={cancellingShow}
                onClick={() => void executeCancelShow(cancelSummary.showId)}
              >
                Re-run for failures
              </Button>
            )}
            <Button variant="secondary" onClick={() => setCancelSummary(null)}>
              Close
            </Button>
          </>
        }
      >
        {cancelSummary && (
          <div className="space-y-4">
            <KeyValueList
              items={[
                { label: 'Show Status', value: <StatusBadge status={cancelSummary.showStatus} /> },
                { label: 'Cancelled Bookings', value: String(cancelSummary.cancelledBookings) },
                { label: 'Refunded Bookings (MOCK)', value: String(cancelSummary.refundedBookings) },
                { label: 'Zero-Amount Bookings', value: String(cancelSummary.zeroAmountBookings) },
                { label: 'Skipped Used Tickets', value: String(cancelSummary.skippedUsedTickets) },
              ]}
            />

            {cancelSummary.failures.length > 0 && (
              <div className="space-y-2 rounded-lg border border-danger/30 bg-danger-bg p-3 text-xs text-danger">
                <p className="font-bold">
                  {cancelSummary.failures.length} booking settlement(s) failed and can be safely
                  re-run:
                </p>
                <ul className="list-disc space-y-1 pl-4">
                  {cancelSummary.failures.map((f) => (
                    <li key={f.bookingId}>
                      Booking #{f.bookingId} ({f.code}): {f.message}
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  )
}

export default AdminShowsPage
