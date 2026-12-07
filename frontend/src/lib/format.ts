export function formatDuration(minutes: number | null | undefined): string {
  if (minutes === null || minutes === undefined || !Number.isFinite(minutes) || minutes <= 0) {
    return '0m'
  }
  const whole = Math.floor(minutes)
  const hrs = Math.floor(whole / 60)
  const mins = whole % 60
  if (hrs === 0) return `${mins}m`
  return `${hrs}h ${mins}m`
}

export function formatSeatList(
  seats: ReadonlyArray<string | { seatNumber: string }>,
): string {
  return seats
    .map((seat) => (typeof seat === 'string' ? seat : seat.seatNumber))
    .filter((label) => Boolean(label && label.trim()))
    .join(', ')
}

export function readCookie(name: string): string | null {
  if (typeof document === 'undefined' || !document.cookie) {
    return null
  }
  const pairs = document.cookie.split(';')
  for (const pair of pairs) {
    const idx = pair.indexOf('=')
    if (idx === -1) continue
    const key = pair.slice(0, idx).trim()
    if (key === name) {
      const rawValue = pair.slice(idx + 1).trim()
      try {
        return decodeURIComponent(rawValue)
      } catch {
        return rawValue
      }
    }
  }
  return null
}

export function formatCountdownMmSs(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds))
  const mins = Math.floor(safe / 60)
  const secs = safe % 60
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`
}

export function formatCompactCount(count: number | null | undefined): string {
  if (count === null || count === undefined || !Number.isFinite(count) || count < 0) {
    return '0'
  }
  if (count >= 1000) {
    return `${(count / 1000).toFixed(1).replace(/\.0$/, '')}K`
  }
  return String(Math.floor(count))
}
