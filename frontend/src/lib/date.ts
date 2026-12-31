const DEFAULT_IST_TIMEZONE = 'Asia/Kolkata'

const MONTH_NAMES = [
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
] as const

function formatPartsToStandard(
  day: string,
  monthShort: string,
  year: string,
  hour: string,
  minute: string,
  dayPeriod: string,
): { date: string; time: string; combined: string } {
  const paddedDay = day.padStart(2, '0')
  const paddedHour = hour.padStart(2, '0')
  const paddedMin = minute.padStart(2, '0')
  const period = dayPeriod.toUpperCase()
  const dateStr = `${paddedDay} ${monthShort} ${year}`
  const timeStr = `${paddedHour}:${paddedMin} ${period}`
  return { date: dateStr, time: timeStr, combined: `${dateStr}, ${timeStr}` }
}

function formatDateWithIntl(date: Date, timeZone: string): { date: string; time: string; combined: string } {
  const formatter = new Intl.DateTimeFormat('en-GB', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: true,
    timeZone,
  })
  const parts = formatter.formatToParts(date)
  const get = (type: Intl.DateTimeFormatPartTypes) =>
    parts.find((p) => p.type === type)?.value ?? ''
  const monthRaw = get('month').replace(/\.$/, '')
  const monthShort = monthRaw.slice(0, 3)
  const period = (get('dayPeriod') || 'AM').toUpperCase()
  return formatPartsToStandard(
    get('day'),
    monthShort,
    get('year'),
    get('hour'),
    get('minute'),
    period,
  )
}

function formatLocalDateString(localDate: string): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(localDate.trim())
  if (!m) return localDate
  const monthIdx = Number.parseInt(m[2], 10) - 1
  const monthShort = MONTH_NAMES[monthIdx] ?? m[2]
  return `${m[3]} ${monthShort} ${m[1]}`
}

function formatLocalTimeString(localTime: string): string {
  const m = /^(\d{1,2}):(\d{2})(?::\d{2})?$/.exec(localTime.trim())
  if (!m) return localTime.toUpperCase()
  const h24 = Number.parseInt(m[1], 10)
  const min = m[2]
  if (h24 < 0 || h24 > 23) return localTime.toUpperCase()
  const period = h24 >= 12 ? 'PM' : 'AM'
  const h12 = h24 % 12 === 0 ? 12 : h24 % 12
  return `${String(h12).padStart(2, '0')}:${min} ${period}`
}

export function formatUtcInstant(
  isoUtc: string | null | undefined,
  timeZone?: string,
  options?: Intl.DateTimeFormatOptions,
): string {
  if (!isoUtc) return '—'
  const date = new Date(isoUtc)
  if (Number.isNaN(date.getTime())) return '—'
  const effectiveTz = timeZone || DEFAULT_IST_TIMEZONE
  if (options && Object.keys(options).length > 0) {
    try {
      return new Intl.DateTimeFormat('en-GB', {
        timeZone: effectiveTz,
        ...options,
      }).format(date)
    } catch {
      return formatDateWithIntl(date, DEFAULT_IST_TIMEZONE).combined
    }
  }
  try {
    return formatDateWithIntl(date, effectiveTz).combined
  } catch {
    return formatDateWithIntl(date, DEFAULT_IST_TIMEZONE).combined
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
  const effectiveTz = timezone || DEFAULT_IST_TIMEZONE

  // Use wall-clock localDate/localTime directly so IST showtimes never shift
  if (localDate && localTime) {
    return {
      date: formatLocalDateString(localDate),
      time: formatLocalTimeString(localTime),
    }
  }

  if (startAtLocal) {
    const isoMatch = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/.exec(startAtLocal.trim())
    if (isoMatch) {
      return {
        date: localDate ? formatLocalDateString(localDate) : formatLocalDateString(isoMatch[1]),
        time: localTime ? formatLocalTimeString(localTime) : formatLocalTimeString(isoMatch[2]),
      }
    }
    const parsed = new Date(startAtLocal)
    if (!Number.isNaN(parsed.getTime())) {
      const formatted = formatDateWithIntl(parsed, effectiveTz)
      return {
        date: localDate ? formatLocalDateString(localDate) : formatted.date,
        time: localTime ? formatLocalTimeString(localTime) : formatted.time,
      }
    }
  }

  if (startAtUtc) {
    const parsed = new Date(startAtUtc)
    if (!Number.isNaN(parsed.getTime())) {
      const formatted = formatDateWithIntl(parsed, effectiveTz)
      return {
        date: localDate ? formatLocalDateString(localDate) : formatted.date,
        time: localTime ? formatLocalTimeString(localTime) : formatted.time,
      }
    }
  }

  return {
    date: localDate ? formatLocalDateString(localDate) : '—',
    time: localTime ? formatLocalTimeString(localTime) : '—',
  }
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

export const DEFAULT_BOOKING_WINDOW_DAYS = 15
/** @deprecated Use useBookingWindow() / DEFAULT_BOOKING_WINDOW_DAYS instead. */
export const DATE_STRIP_DAYS = DEFAULT_BOOKING_WINDOW_DAYS

export interface DateStripOption {
  dateIso: string
  dayShort: string
  dayNum: string
  monthShort: string
  relativeLabel?: 'Today' | 'Tomorrow'
  isWeekend: boolean
}

export function buildDateStripOptions(
  days: number = DEFAULT_BOOKING_WINDOW_DAYS,
  timeZone = DEFAULT_IST_TIMEZONE,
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
    const dayShort = weekdayFmt.format(dt).toUpperCase()
    out.push({
      dateIso: isoFmt.format(dt),
      dayShort,
      dayNum: dayFmt.format(dt),
      monthShort: monthFmt.format(dt).toUpperCase(),
      relativeLabel: i === 0 ? 'Today' : i === 1 ? 'Tomorrow' : undefined,
      isWeekend: dayShort === 'SAT' || dayShort === 'SUN' || dayShort === 'FRI',
    })
  }
  return out
}

export function buildBookingWindowDates(
  firstDateIso: string,
  days: number,
  timeZone = DEFAULT_IST_TIMEZONE,
): DateStripOption[] {
  const parts = firstDateIso.split('-').map((n) => Number.parseInt(n, 10))
  if (parts.length !== 3 || parts.some((p) => Number.isNaN(p))) {
    return buildDateStripOptions(days, timeZone)
  }
  const baseUtcMs = Date.UTC(parts[0], parts[1] - 1, parts[2], 6, 0, 0)
  return buildDateStripOptions(days, timeZone, baseUtcMs)
}
