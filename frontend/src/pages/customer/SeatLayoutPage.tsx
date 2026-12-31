import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { createBookingHold, getMovieDetail, getShowSeatLayout, getTheaterShowsGrouped } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { BookingStepper } from '../../features/booking/BookingStepper'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Checkbox } from '../../components/ui/CheckboxRadioToggle'
import { Skeleton } from '../../components/ui/Skeleton'
import {
  ScreenCurveIndicator,
  SeatLegend,
  SeatTierSection,
} from '../../features/booking/SeatCanvas'
import { VenueTermsModal } from '../../features/booking/VenueTermsModal'

const LazyCinema3DSeatPreview = lazy(() =>
  import('../../features/booking/Cinema3DSeatPreview').then((m) => ({
    default: m.Cinema3DSeatPreview,
  })),
)
import { startSeatSelection } from '../../features/showtimes/seatSelection'
import { formatShowDateAndTime } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import {
  clearGuestSeatSelection,
  loadGuestSeatSelection,
  saveGuestSeatSelection,
} from '../../lib/guestSeatSelection'
import {
  clearActionIdempotencyKey,
  getOrCreateActionIdempotencyKey,
} from '../../lib/idempotency'
import { formatInr } from '../../lib/money'
import type {
  ApiError,
  MovieDetailDto,
  MovieWithShowsDto,
  PublicShowSummaryDto,
  SeatLayoutDto,
  SeatLayoutItemDto,
  TierPriceSummaryDto,
} from '../../types'

const POLL_INTERVAL_MS = 15_000
const MAX_SEATS_PER_BOOKING = 10

function parseTargetCount(raw: string | null): number {
  const parsed = Number.parseInt(raw ?? '', 10)
  if (!Number.isInteger(parsed) || parsed < 1) return 2
  return Math.min(MAX_SEATS_PER_BOOKING, parsed)
}

function findContiguousRowSeats(
  allSeats: readonly SeatLayoutItemDto[],
  clickedSeat: SeatLayoutItemDto,
  targetCount: number,
): number[] {
  const rowSeats = allSeats
    .filter((s) => s.row === clickedSeat.row && s.categoryId === clickedSeat.categoryId)
    .sort((a, b) => a.column - b.column)

  const startIndex = rowSeats.findIndex((s) => s.seatId === clickedSeat.seatId)
  if (startIndex === -1) return [clickedSeat.seatId]

  const picked: SeatLayoutItemDto[] = [clickedSeat]
  // Expand to the right across contiguous column numbers while seats are AVAILABLE
  for (let i = startIndex + 1; i < rowSeats.length && picked.length < targetCount; i += 1) {
    const prev = rowSeats[i - 1]
    const next = rowSeats[i]
    if (next.column !== prev.column + 1 || next.effectiveStatus !== 'AVAILABLE') {
      break
    }
    picked.push(next)
  }

  // If more seats needed, expand left from startIndex without crossing aisle gaps
  for (let i = startIndex - 1; i >= 0 && picked.length < targetCount; i -= 1) {
    const rightNeighbor = rowSeats[i + 1]
    const leftCandidate = rowSeats[i]
    if (
      rightNeighbor.column !== leftCandidate.column + 1 ||
      leftCandidate.effectiveStatus !== 'AVAILABLE'
    ) {
      break
    }
    picked.unshift(leftCandidate)
  }

  return picked.map((s) => s.seatId)
}

export function SeatLayoutPage() {
  const { showId } = useParams<{ showId: string }>()
  const parsedShowId = Number.parseInt(showId ?? '', 10)
  const validShowId = Number.isInteger(parsedShowId) && parsedShowId > 0

  const [searchParams, setSearchParams] = useSearchParams()
  const navigate = useNavigate()
  const location = useLocation()
  const { status: authStatus } = useAuth()
  const { showToast } = useToast()

  const targetCount = parseTargetCount(searchParams.get('count'))
  const [layout, setLayout] = useState<SeatLayoutDto | null>(null)
  const [loading, setLoading] = useState(validShowId)
  const [loadError, setLoadError] = useState<ApiError | null>(null)
  const [selectedIds, setSelectedIds] = useState<number[]>([])
  const [autoSelectContiguous, setAutoSelectContiguous] = useState(true)
  const [show3DPreview, setShow3DPreview] = useState(false)
  const [zoom, setZoom] = useState(1)
  const [termsOpen, setTermsOpen] = useState(false)
  const [reserving, setReserving] = useState(false)
  const [siblingShows, setSiblingShows] = useState<PublicShowSummaryDto[]>([])
  const [movieDetail, setMovieDetail] = useState<MovieDetailDto | null>(null)
  const footerRef = useRef<HTMLDivElement | null>(null)
  const [footerHeight, setFooterHeight] = useState(96)

  useEffect(() => {
    const el = footerRef.current
    if (!el || typeof ResizeObserver === 'undefined') return
    const update = () => {
      const h = el.getBoundingClientRect().height
      if (h > 0) setFooterHeight(Math.ceil(h))
    }
    update()
    const obs = new ResizeObserver(update)
    obs.observe(el)
    return () => obs.disconnect()
  }, [selectedIds.length])

  const selectedIdsRef = useRef<number[]>([])
  useEffect(() => {
    selectedIdsRef.current = selectedIds
  }, [selectedIds])

  const restoredGuestRef = useRef<number | null>(null)
  const authStatusRef = useRef(authStatus)
  useEffect(() => {
    authStatusRef.current = authStatus
  }, [authStatus])

  const fetchLayout = useCallback(
    async (silent = false) => {
      if (!validShowId) return
      if (!silent) {
        setLoading(true)
        setLoadError(null)
      }
      try {
        const fresh = await getShowSeatLayout(parsedShowId)
        setLayout(fresh)

        const availableMap = new Set(
          fresh.seats
            .filter((s) => s.effectiveStatus === 'AVAILABLE')
            .map((s) => s.seatId),
        )

        // Reconcile any currently selected seats after background poll or refresh
        const prevSelected = selectedIdsRef.current
        if (prevSelected.length > 0) {
          const remaining = prevSelected.filter((id) => availableMap.has(id))
          if (remaining.length !== prevSelected.length) {
            setSelectedIds(remaining)
            showToast({
              title: 'Seats updated',
              description:
                'Some selected seats were just reserved or booked and have been deselected.',
              variant: 'warning',
            })
          }
        }
      } catch (err) {
        if (!silent) {
          const apiErr = isApiError(err) ? err : normalizeApiError(err)
          setLoadError(apiErr)
        }
      } finally {
        if (!silent) {
          setLoading(false)
        }
      }
    },
    [validShowId, parsedShowId, showToast],
  )

  useEffect(() => {
    if (authStatus !== 'authenticated' || !layout || layout.showId !== parsedShowId) {
      return
    }
    if (restoredGuestRef.current === parsedShowId) {
      return
    }
    restoredGuestRef.current = parsedShowId
    const saved = loadGuestSeatSelection(parsedShowId)
    if (!saved) return
    clearGuestSeatSelection()
    const availableMap = new Set(
      layout.seats
        .filter((s) => s.effectiveStatus === 'AVAILABLE')
        .map((s) => s.seatId),
    )
    const validRestored = saved.seatIds.filter((id) => availableMap.has(id))
    void Promise.resolve().then(() => {
      setSelectedIds(validRestored)
      if (validRestored.length < saved.seatIds.length) {
        showToast({
          title: 'Some seats changed availability',
          description: 'Previously chosen seats were re-validated against the latest map.',
          variant: 'warning',
        })
      }
    })
  }, [authStatus, layout, parsedShowId, showToast])

  const prevShowIdRef = useRef<number>(parsedShowId)
  useEffect(() => {
    let cancelled = false
    const showChanged = prevShowIdRef.current !== parsedShowId
    prevShowIdRef.current = parsedShowId
    if (showChanged) {
      restoredGuestRef.current = null
    }
    void Promise.resolve().then(() => {
      if (cancelled) return undefined
      if (showChanged) {
        setSelectedIds([])
      }
      return fetchLayout(false)
    })
    return () => {
      cancelled = true
    }
  }, [parsedShowId, fetchLayout])

  // Load sibling showtimes for this movie at the same theatre without extra backend endpoints
  useEffect(() => {
    if (!layout) return
    let cancelled = false
    getTheaterShowsGrouped(layout.theaterId, layout.localDate)
      .then((movies: MovieWithShowsDto[]) => {
        if (cancelled) return
        const match = movies.find((m) => m.id === layout.movieId)
        setSiblingShows(match?.shows ?? [])
      })
      .catch(() => {
        if (!cancelled) setSiblingShows([])
      })
    return () => {
      cancelled = true
    }
  }, [layout])

  // Enrich 3D screen with movie poster/backdrop & trailer URL
  useEffect(() => {
    if (!layout?.movieId) return
    const controller = new AbortController()
    getMovieDetail(layout.movieId, undefined, controller.signal)
      .then((detail) => {
        if (!controller.signal.aborted) {
          setMovieDetail(detail)
        }
      })
      .catch(() => {
        // Non-blocking enrichment for 3D theatre screen
      })
    return () => controller.abort()
  }, [layout?.movieId])

  // 15-second live polling paused while tab is hidden
  useEffect(() => {
    if (!validShowId || !layout) return
    let intervalId: number | undefined

    const startPolling = () => {
      if (intervalId !== undefined) window.clearInterval(intervalId)
      intervalId = window.setInterval(() => {
        if (document.visibilityState !== 'hidden') {
          void fetchLayout(true)
        }
      }, POLL_INTERVAL_MS)
    }

    startPolling()

    const handleVisibility = () => {
      if (document.visibilityState === 'visible') {
        void fetchLayout(true)
        startPolling()
      } else if (intervalId !== undefined) {
        window.clearInterval(intervalId)
        intervalId = undefined
      }
    }

    document.addEventListener('visibilitychange', handleVisibility)
    return () => {
      if (intervalId !== undefined) window.clearInterval(intervalId)
      document.removeEventListener('visibilitychange', handleVisibility)
    }
  }, [validShowId, layout, fetchLayout])

  const selectedSet = useMemo(() => new Set(selectedIds), [selectedIds])
  const seatById = useMemo(() => {
    const map = new Map<number, SeatLayoutItemDto>()
    for (const s of layout?.seats ?? []) {
      map.set(s.seatId, s)
    }
    return map
  }, [layout])

  const selectedSeats = useMemo(
    () =>
      selectedIds
        .map((id) => seatById.get(id))
        .filter((s): s is SeatLayoutItemDto => Boolean(s))
        .sort((a, b) => a.row.localeCompare(b.row) || a.column - b.column),
    [selectedIds, seatById],
  )

  const selectedSubtotal = useMemo(
    () => selectedSeats.reduce((sum, s) => sum + s.price, 0),
    [selectedSeats],
  )

  const hasHeldByMe = useMemo(
    () => (layout?.seats ?? []).some((s) => s.effectiveStatus === 'HELD_BY_ME'),
    [layout],
  )

  const isSoldOut =
    layout !== null &&
    (layout.availableSeats <= 0 ||
      !layout.seats.some((s) => s.effectiveStatus === 'AVAILABLE'))

  const handleToggleSeat = (seat: SeatLayoutItemDto) => {
    if (!layout || seat.effectiveStatus !== 'AVAILABLE') return

    if (selectedSet.has(seat.seatId)) {
      setSelectedIds((prev) => prev.filter((id) => id !== seat.seatId))
      return
    }

    if (autoSelectContiguous && (selectedIds.length === 0 || selectedIds.length >= targetCount)) {
      const contiguous = findContiguousRowSeats(layout.seats, seat, targetCount)
      setSelectedIds(contiguous.slice(0, MAX_SEATS_PER_BOOKING))
      return
    }

    if (selectedIds.length >= MAX_SEATS_PER_BOOKING) {
      showToast({
        title: `Maximum ${MAX_SEATS_PER_BOOKING} seats per booking`,
        variant: 'warning',
      })
      return
    }

    setSelectedIds((prev) => [...prev, seat.seatId])
  }

  const handleEditCount = () => {
    if (!layout) return
    const tierSummary: TierPriceSummaryDto[] = layout.tiers.map((t) => ({
      category: t.name,
      minimumPrice: t.minimumPrice,
      maximumPrice: t.maximumPrice,
    }))
    startSeatSelection({
      showId: layout.showId,
      theatreName: layout.theaterName,
      movieTitle: layout.movieTitle,
      startAtLocal: layout.startAtLocal,
      availableSeats: layout.availableSeats,
      tierPriceSummary: tierSummary,
      initialCount: targetCount,
      onSelected: (nextCount) => {
        const nextParams = new URLSearchParams(searchParams)
        nextParams.set('count', String(nextCount))
        setSearchParams(nextParams, { replace: true })
      },
    })
  }

  const handleAcceptTerms = async () => {
    if (!layout || selectedIds.length === 0 || selectedIds.length > MAX_SEATS_PER_BOOKING) {
      return
    }

    const sortedSeatIds = [...selectedIds].sort((a, b) => a - b)

    if (authStatus !== 'authenticated') {
      saveGuestSeatSelection({
        showId: layout.showId,
        seatIds: sortedSeatIds,
        targetCount,
      })
      setTermsOpen(false)
      const returnPath = `${location.pathname}${location.search}`
      navigate(`/login?next=${encodeURIComponent(returnPath)}`)
      return
    }

    // Verify all selected seats match the active show & screen
    const invalidScreen = selectedSeats.some((s) => s.screenId !== layout.screenId)
    if (invalidScreen) {
      showToast({
        title: 'Invalid seat selection',
        description: 'All seats must belong to the same auditorium screen.',
        variant: 'danger',
      })
      return
    }

    const intentId = `hold:${layout.showId}:${sortedSeatIds.join(',')}`
    const idempotencyKey = getOrCreateActionIdempotencyKey(intentId)

    setReserving(true)
    try {
      const hold = await createBookingHold(
        {
          showId: layout.showId,
          seatIds: sortedSeatIds,
        },
        idempotencyKey,
      )
      clearActionIdempotencyKey(intentId)
      clearGuestSeatSelection()
      setTermsOpen(false)
      navigate(`/grab-a-bite/${hold.bookingId}`)
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.status === 409) {
        clearActionIdempotencyKey(intentId)
        setTermsOpen(false)
        setSelectedIds([])
        showToast({
          title: 'Selected seats were just reserved by another customer. Refreshing map...',
          variant: 'danger',
        })
        await fetchLayout(true)
      } else {
        showToast({
          title: 'Unable to hold seats',
          description: apiErr.detail,
          variant: 'danger',
          requestId: apiErr.requestId,
        })
      }
    } finally {
      setReserving(false)
    }
  }

  if (!validShowId || loadError?.status === 404 || loadError?.status === 410) {
    return (
      <EmptyState
        title="Showtime unavailable"
        description={
          loadError?.detail ?? 'This showtime is no longer available for booking.'
        }
        action={
          <Link
            to="/movies"
            className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Browse Movies
          </Link>
        }
      />
    )
  }

  if (loading && !layout) {
    return (
      <div className="space-y-4" aria-busy="true">
        <Skeleton className="h-24 w-full rounded-2xl" />
        <Skeleton className="h-96 w-full rounded-2xl" />
      </div>
    )
  }

  if (loadError && !layout) {
    return (
      <ErrorState
        title="Unable to load seat layout"
        error={loadError}
        onRetry={() => void fetchLayout(false)}
      />
    )
  }

  if (!layout) return null

  const { date, time } = formatShowDateAndTime({
    localDate: layout.localDate,
    startAtLocal: layout.startAtLocal,
    startAtUtc: layout.startAtUtc,
    timezone: layout.timezone,
  })

  const seatsByCategory = new Map<number, SeatLayoutItemDto[]>()
  for (const seat of layout.seats) {
    const group = seatsByCategory.get(seat.categoryId)
    if (group) group.push(seat)
    else seatsByCategory.set(seat.categoryId, [seat])
  }

  return (
    <div
      className="mb-20 space-y-5 md:mb-0"
      style={{ paddingBottom: `${footerHeight + 24}px` }}
    >
      <BookingStepper currentStep="seats" />
      {/* SeatHeaderBar */}
      <div className="rounded-2xl bg-slate-header p-5 text-text-inverse shadow-sm">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1">
            <div className="flex flex-wrap items-center gap-3 text-xs font-semibold">
              <Link
                to={`/movies/${layout.movieId}/showtimes`}
                className="text-text-inverse/85 hover:text-text-inverse"
              >
                ‹ Back to Showtimes
              </Link>
              <Link to="/" className="text-text-inverse/75 hover:text-text-inverse">
                Home
              </Link>
              <Link to="/bookings" className="text-text-inverse/75 hover:text-text-inverse">
                My Bookings
              </Link>
            </div>
            <h1 className="text-xl font-extrabold sm:text-2xl">{layout.movieTitle}</h1>
            <p className="text-sm text-text-inverse/85">
              {layout.theaterName} · {layout.screenName} · {layout.formatCode} ·{' '}
              {layout.languageName}
            </p>
            <p className="text-xs text-text-inverse/75">
              {date} · {time}
            </p>
          </div>

          <div className="flex items-center gap-2">
            <Button
              variant="secondary"
              size="sm"
              onClick={handleEditCount}
              aria-label="Edit Ticket Count"
            >
              {targetCount} {targetCount === 1 ? 'Ticket' : 'Tickets'} ✎
            </Button>
          </div>
        </div>

        {siblingShows.length > 1 && (
          <div className="mt-4 flex flex-wrap items-center gap-2 border-t border-text-inverse/15 pt-3">
            <span className="text-xs font-semibold text-text-inverse/75">
              Other showtimes:
            </span>
            {siblingShows.map((sibling) => {
              const sibTime = formatShowDateAndTime({
                localDate: sibling.localDate,
                startAtLocal: sibling.startAtLocal,
                startAtUtc: sibling.startAtUtc,
                timezone: layout.timezone,
              }).time
              const isCurrent = sibling.showId === layout.showId
              const isDisabled = sibling.availableSeats <= 0
              return (
                <button
                  key={sibling.showId}
                  type="button"
                  disabled={isCurrent || isDisabled}
                  onClick={() =>
                    navigate(`/shows/${sibling.showId}/seats?count=${targetCount}`)
                  }
                  className={
                    isCurrent
                      ? 'rounded-lg bg-crimson px-2.5 py-1 text-xs font-bold text-text-inverse'
                      : 'rounded-lg bg-slate-hover px-2.5 py-1 text-xs font-medium text-text-inverse hover:opacity-90 disabled:opacity-45'
                  }
                >
                  {sibTime} ({sibling.formatCode})
                </button>
              )
            })}
          </div>
        )}
      </div>

      {isSoldOut && (
        <div
          role="status"
          className="rounded-xl border border-danger/30 bg-danger-bg px-4 py-3 text-sm font-semibold text-danger"
        >
          Show is currently Sold Out — choose another showtime above or return to movie showtimes.
        </div>
      )}

      {hasHeldByMe && (
        <div
          role="status"
          className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-seat-filling-fast/40 bg-warning-bg px-4 py-3 text-xs font-medium text-warning"
        >
          <span>
            You have active held seats on this show. Resume existing checkout from My Bookings
            or wait for the 10-minute hold to expire.
          </span>
          <Link to="/bookings" className="font-bold underline">
            My Bookings
          </Link>
        </div>
      )}

      {/* Controls & Legend */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Checkbox
          label={`Auto-select up to ${targetCount} contiguous seats`}
          checked={autoSelectContiguous}
          onChange={(e) => setAutoSelectContiguous(e.target.checked)}
        />

        <div className="flex items-center gap-1.5" role="group" aria-label="Seat map zoom">
          <Button
            variant="secondary"
            size="sm"
            onClick={() => setZoom((z) => Math.max(0.8, Number((z - 0.1).toFixed(2))))}
            aria-label="Zoom out seat map"
          >
            −
          </Button>
          <span className="min-w-12 text-center text-xs font-semibold text-text-secondary tabular-nums">
            {Math.round(zoom * 100)}%
          </span>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => setZoom((z) => Math.min(1.3, Number((z + 0.1).toFixed(2))))}
            aria-label="Zoom in seat map"
          >
            +
          </Button>
        </div>
      </div>

      <SeatLegend />

      {(() => {
        const allSeats = layout.seats
        const rowsOrder = Array.from(new Set(allSeats.map((s) => s.row)))
        const maxColumn = allSeats.reduce((m, s) => Math.max(m, s.column), 1)
        const midRowStart = Math.floor(rowsOrder.length * 0.3)
        const midRowEnd = Math.ceil(rowsOrder.length * 0.7)
        const bestRows = new Set(rowsOrder.slice(midRowStart, Math.max(midRowStart + 1, midRowEnd)))
        const minCol = Math.ceil(maxColumn * 0.25)
        const maxCol = Math.floor(maxColumn * 0.75)
        const bestViewIds = new Set(
          allSeats
            .filter((s) => bestRows.has(s.row) && s.column >= minCol && s.column <= maxCol)
            .map((s) => s.seatId),
        )
        const activeSelectedSeat =
          selectedSeats.length > 0 ? selectedSeats[selectedSeats.length - 1] : null
        return (
          <div className="space-y-5">
            <Card className="overflow-hidden p-4 sm:p-6">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <span className="text-xs font-semibold text-text-secondary">
                  Tap seats below to select
                </span>
                <Button
                  type="button"
                  variant={show3DPreview ? 'primary' : 'secondary'}
                  size="sm"
                  onClick={() => setShow3DPreview((prev) => !prev)}
                >
                  {show3DPreview ? 'Hide 3D View' : 'View in 3D'}
                </Button>
              </div>

              <ScreenCurveIndicator />

              <div className="mt-4 overflow-x-auto pb-2" tabIndex={0} aria-label="Auditorium seat map">
                <div
                  className="min-w-fit space-y-6 transition-transform origin-top-left"
                  style={{ transform: zoom === 1 ? undefined : `scale(${zoom})` }}
                >
                  {layout.tiers.map((tier) => {
                    const tierSeats = seatsByCategory.get(tier.categoryId) ?? []
                    if (tierSeats.length === 0) return null
                    return (
                      <SeatTierSection
                        key={tier.categoryId}
                        tier={tier}
                        seats={tierSeats}
                        selectedIds={selectedSet}
                        bestViewIds={bestViewIds}
                        onToggleSeat={handleToggleSeat}
                        disabled={reserving}
                      />
                    )
                  })}
                </div>
              </div>
            </Card>

            {show3DPreview && (
              <Suspense
                fallback={
                  <Card className="flex h-64 items-center justify-center text-sm text-text-secondary">
                    Loading 3D seat preview…
                  </Card>
                }
              >
                <LazyCinema3DSeatPreview
                  movieTitle={layout.movieTitle}
                  theaterName={layout.theaterName}
                  screenName={layout.screenName}
                  formatCode={layout.formatCode}
                  seats={allSeats}
                  selectedIds={selectedSet}
                  bestViewIds={bestViewIds}
                  activeSeat={activeSelectedSeat}
                  rowsOrder={rowsOrder}
                  maxColumn={maxColumn}
                  posterUrl={movieDetail?.posterUrl}
                  backdropUrl={movieDetail?.backdropUrl}
                  trailerUrl={movieDetail?.trailerUrl}
                  trailerWatchUrl={movieDetail?.trailerWatchUrl}
                  onSelectSeat={(s) => {
                    handleToggleSeat(s)
                  }}
                  disabled={reserving}
                />
              </Suspense>
            )}
          </div>
        )
      })()}

      {/* CheckoutStickyFooter */}
      <div
        ref={footerRef}
        data-testid="seat-checkout-footer"
        className="fixed right-0 bottom-0 left-0 z-40 border-t border-border bg-surface/95 px-4 pt-3 pb-[calc(0.75rem+env(safe-area-inset-bottom,0px))] shadow-lg backdrop-blur"
      >
        <div className="mx-auto flex max-w-4xl flex-wrap items-center justify-between gap-3">
          <div className="min-w-0 flex-1">
            {selectedSeats.length > 0 ? (
              <>
                <p className="text-sm font-bold text-text-primary">
                  {selectedSeats.length}{' '}
                  {selectedSeats.length === 1 ? 'Seat' : 'Seats'}:{' '}
                  {selectedSeats.map((s) => s.label).join(', ')}
                </p>
                <p className="text-xs font-semibold text-text-secondary tabular-nums">
                  Ticket Subtotal: {formatInr(selectedSubtotal)}
                  {selectedSeats.length !== targetCount && (
                    <span className="ml-2 text-warning">
                      (Selected {selectedSeats.length} of {targetCount} requested)
                    </span>
                  )}
                </p>
              </>
            ) : (
              <p className="text-sm text-text-secondary">
                Select up to {targetCount}{' '}
                {targetCount === 1 ? 'seat' : 'seats'} from the auditorium map
              </p>
            )}
          </div>

          <div className="ml-auto flex shrink-0 items-center gap-2">
            {selectedSeats.length > 0 && (
              <Badge variant="crimson" className="tabular-nums">
                {formatInr(selectedSubtotal)}
              </Badge>
            )}
            <Button
              disabled={isSoldOut || selectedSeats.length === 0 || reserving}
              onClick={() => setTermsOpen(true)}
            >
              Confirm Seats
            </Button>
          </div>
        </div>
      </div>

      <VenueTermsModal
        open={termsOpen}
        theatreName={layout.theaterName}
        allowsCancellation={layout.allowsCancellation}
        seatNumbers={selectedSeats.map((s) => s.label)}
        submitting={reserving}
        onAccept={() => void handleAcceptTerms()}
        onCancel={() => setTermsOpen(false)}
      />
    </div>
  )
}

export default SeatLayoutPage
