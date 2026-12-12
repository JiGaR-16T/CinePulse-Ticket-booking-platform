import type { PublicShowSummaryDto } from '../../types'

export interface ShowtimeBucket {
  key: 'MORNING' | 'AFTERNOON' | 'EVENING' | 'NIGHT'
  label: string
  shows: PublicShowSummaryDto[]
}

function resolveLocalHour(show: PublicShowSummaryDto, timeZone: string): number {
  const localMatch = /T(\d{2}):(\d{2})/.exec(show.startAtLocal ?? '')
  if (localMatch) {
    return Number.parseInt(localMatch[1], 10)
  }
  try {
    const dt = new Date(show.startAtUtc)
    const parts = new Intl.DateTimeFormat('en-GB', {
      hour: '2-digit',
      hour12: false,
      timeZone,
    }).formatToParts(dt)
    const hourStr = parts.find((p) => p.type === 'hour')?.value ?? '12'
    return Number.parseInt(hourStr, 10)
  } catch {
    return 12
  }
}

export function groupShowsByTimeOfDay(
  shows: readonly PublicShowSummaryDto[],
  timeZone = 'Asia/Kolkata',
): ShowtimeBucket[] {
  const morning: PublicShowSummaryDto[] = []
  const afternoon: PublicShowSummaryDto[] = []
  const evening: PublicShowSummaryDto[] = []
  const night: PublicShowSummaryDto[] = []

  for (const show of shows) {
    const hr = resolveLocalHour(show, timeZone)
    if (hr < 12) morning.push(show)
    else if (hr < 16) afternoon.push(show)
    else if (hr < 20) evening.push(show)
    else night.push(show)
  }

  const buckets: ShowtimeBucket[] = []
  if (morning.length > 0) buckets.push({ key: 'MORNING', label: 'Morning', shows: morning })
  if (afternoon.length > 0) buckets.push({ key: 'AFTERNOON', label: 'Afternoon', shows: afternoon })
  if (evening.length > 0) buckets.push({ key: 'EVENING', label: 'Evening', shows: evening })
  if (night.length > 0) buckets.push({ key: 'NIGHT', label: 'Night', shows: night })
  return buckets
}
