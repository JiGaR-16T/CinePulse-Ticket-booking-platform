export function formatUtcInstant(
  isoUtc: string | null | undefined,
  timeZone?: string,
  options?: Intl.DateTimeFormatOptions,
): string {
  if (!isoUtc) return '—'
  const date = new Date(isoUtc)
  if (Number.isNaN(date.getTime())) return '—'
  try {
    const formatter = new Intl.DateTimeFormat('en-IN', {
      dateStyle: 'medium',
      timeStyle: 'short',
      ...(timeZone ? { timeZone } : {}),
      ...options,
    })
    return formatter.format(date)
  } catch {
    return new Intl.DateTimeFormat('en-IN', {
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(date)
  }
}

export function formatShowDateAndTime(params: {
  localDate?: string | null
  localTime?: string | null
  startAtLocal?: string | null
  startAtUtc?: string | null
  timezone?: string
}): { date: string; time: string } {
  const { localDate, localTime, startAtLocal, startAtUtc, timezone } = params
  if (localDate && localTime) {
    return { date: localDate, time: localTime }
  }
  if (startAtLocal) {
    const parsed = new Date(startAtLocal)
    if (!Number.isNaN(parsed.getTime())) {
      const dateStr = localDate || startAtLocal.slice(0, 10)
      const timeStr =
        localTime ||
        new Intl.DateTimeFormat('en-IN', {
          hour: '2-digit',
          minute: '2-digit',
          hour12: true,
          ...(timezone ? { timeZone: timezone } : {}),
        }).format(parsed)
      return { date: dateStr, time: timeStr }
    }
  }
  if (startAtUtc) {
    const parsed = new Date(startAtUtc)
    if (!Number.isNaN(parsed.getTime())) {
      const dateStr =
        localDate ||
        new Intl.DateTimeFormat('en-CA', {
          year: 'numeric',
          month: '2-digit',
          day: '2-digit',
          ...(timezone ? { timeZone: timezone } : {}),
        }).format(parsed)
      const timeStr =
        localTime ||
        new Intl.DateTimeFormat('en-IN', {
          hour: '2-digit',
          minute: '2-digit',
          hour12: true,
          ...(timezone ? { timeZone: timezone } : {}),
        }).format(parsed)
      return { date: dateStr, time: timeStr }
    }
  }
  return { date: localDate || '—', time: localTime || '—' }
}

export function computeRemainingSeconds(
  holdExpiresAt: string | null | undefined,
  serverTime: string | null | undefined,
  elapsedMsSinceSnapshot: number,
): number {
  if (!holdExpiresAt || !serverTime) return 0
  const expiresMs = Date.parse(holdExpiresAt)
  const serverMs = Date.parse(serverTime)
  if (!Number.isFinite(expiresMs) || !Number.isFinite(serverMs)) return 0
  const remainingMs = expiresMs - serverMs - Math.max(0, elapsedMsSinceSnapshot)
  if (remainingMs <= 0) return 0
  return Math.ceil(remainingMs / 1000)
}

export const DATE_STRIP_DAYS = 7

export interface DateStripOption {
  dateIso: string
  dayShort: string
  dayNum: string
  monthShort: string
  relativeLabel?: 'Today' | 'Tomorrow'
}

export function buildDateStripOptions(
  days: number = DATE_STRIP_DAYS,
  timeZone = 'Asia/Kolkata',
  nowMs: number = Date.now(),
): DateStripOption[] {
  const isoFmt = new Intl.DateTimeFormat('en-CA', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    timeZone,
  })
  const weekdayFmt = new Intl.DateTimeFormat('en-US', {
    weekday: 'short',
    timeZone,
  })
  const dayFmt = new Intl.DateTimeFormat('en-US', {
    day: '2-digit',
    timeZone,
  })
  const monthFmt = new Intl.DateTimeFormat('en-US', {
    month: 'short',
    timeZone,
  })

  const out: DateStripOption[] = []
  for (let i = 0; i < days; i += 1) {
    const dt = new Date(nowMs + i * 86_400_000)
    out.push({
      dateIso: isoFmt.format(dt),
      dayShort: weekdayFmt.format(dt).toUpperCase(),
      dayNum: dayFmt.format(dt),
      monthShort: monthFmt.format(dt).toUpperCase(),
      relativeLabel: i === 0 ? 'Today' : i === 1 ? 'Tomorrow' : undefined,
    })
  }
  return out
}
