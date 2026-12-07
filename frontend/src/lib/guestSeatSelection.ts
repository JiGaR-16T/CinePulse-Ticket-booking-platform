export const GUEST_SEAT_SELECTION_KEY = 'cinepulse_guest_seat_selection'

export interface GuestSeatSelection {
  showId: number
  seatIds: number[]
  targetCount: number
}

/**
 * Persists strictly non-sensitive guest seat selection across `/login?next=...` redirects.
 * No tokens, user credentials, or pricing snapshots are ever stored here.
 */
export function saveGuestSeatSelection(selection: GuestSeatSelection): void {
  if (typeof window === 'undefined' || !window.sessionStorage) {
    return
  }
  if (!Number.isInteger(selection.showId) || selection.showId <= 0 || selection.seatIds.length === 0) {
    return
  }
  try {
    window.sessionStorage.setItem(GUEST_SEAT_SELECTION_KEY, JSON.stringify(selection))
  } catch {
    // Ignore storage quota restrictions
  }
}

export function loadGuestSeatSelection(expectedShowId: number): GuestSeatSelection | null {
  if (typeof window === 'undefined' || !window.sessionStorage) {
    return null
  }
  try {
    const raw = window.sessionStorage.getItem(GUEST_SEAT_SELECTION_KEY)
    if (!raw) return null
    const parsed: unknown = JSON.parse(raw)
    if (
      !parsed ||
      typeof parsed !== 'object' ||
      !('showId' in parsed) ||
      !('seatIds' in parsed) ||
      !('targetCount' in parsed)
    ) {
      return null
    }
    const candidate = parsed as { showId: unknown; seatIds: unknown; targetCount: unknown }
    if (candidate.showId !== expectedShowId || !Array.isArray(candidate.seatIds)) {
      return null
    }
    const cleanSeatIds = candidate.seatIds.filter(
      (id): id is number => typeof id === 'number' && Number.isInteger(id) && id > 0,
    )
    if (cleanSeatIds.length === 0) {
      return null
    }
    const targetCount =
      typeof candidate.targetCount === 'number' &&
      Number.isInteger(candidate.targetCount) &&
      candidate.targetCount >= 1 &&
      candidate.targetCount <= 10
        ? candidate.targetCount
        : Math.min(10, cleanSeatIds.length)

    return {
      showId: expectedShowId,
      seatIds: cleanSeatIds.slice(0, 10),
      targetCount,
    }
  } catch {
    return null
  }
}

export function clearGuestSeatSelection(): void {
  if (typeof window === 'undefined' || !window.sessionStorage) {
    return
  }
  try {
    window.sessionStorage.removeItem(GUEST_SEAT_SELECTION_KEY)
  } catch {
    // Ignore storage errors
  }
}
