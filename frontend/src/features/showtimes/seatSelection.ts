import type { TierPriceSummaryDto } from '../../types'

export interface StartSeatSelectionPayload {
  showId: number
  theatreName: string
  movieTitle: string
  startAtLocal: string
  availableSeats: number
  tierPriceSummary: TierPriceSummaryDto[]
  initialCount?: number
  onSelected?: (count: number) => void
}

type NavigateFn = (to: string) => void
type OpenQuantityModalFn = (show: StartSeatSelectionPayload) => void

let registeredNavigator: NavigateFn | null = null
let registeredQuantityOpener: OpenQuantityModalFn | null = null

export function registerSeatSelectionNavigator(navigateFn: NavigateFn | null): void {
  registeredNavigator = navigateFn
}

export function registerSeatQuantityOpener(openerFn: OpenQuantityModalFn | null): void {
  registeredQuantityOpener = openerFn
}

export function navigateToSeatLayout(showId: number, count: number): void {
  const safeCount = Math.max(1, Math.min(10, Math.floor(count)))
  const target = `/shows/${showId}/seats?count=${safeCount}`
  if (registeredNavigator) {
    registeredNavigator(target)
    return
  }
  if (typeof window !== 'undefined') {
    window.history.pushState({}, '', target)
    window.dispatchEvent(new PopStateEvent('popstate'))
  }
}

/**
 * Shared entry point from CinemaShowsPage (4.10) and ShowtimesPage (4.11) into SeatQuantityModal (4.12),
 * navigating to `/shows/:showId/seats?count=n` once confirmed.
 */
export function startSeatSelection(show: StartSeatSelectionPayload): void {
  if (registeredQuantityOpener) {
    registeredQuantityOpener(show)
    return
  }
  const maxSelectable = Math.max(1, Math.min(10, show.availableSeats || 2))
  const defaultCount = Math.min(show.initialCount ?? 2, maxSelectable)
  navigateToSeatLayout(show.showId, defaultCount)
}
