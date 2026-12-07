import { formatShowDateAndTime, formatUtcInstant } from '../../lib/date'

export interface DateTimeDisplayProps {
  isoUtc?: string | null
  localDate?: string | null
  localTime?: string | null
  startAtLocal?: string | null
  timezone?: string
  mode?: 'show' | 'instant'
  className?: string
}

export function DateTimeDisplay({
  isoUtc,
  localDate,
  localTime,
  startAtLocal,
  timezone,
  mode = 'show',
  className,
}: DateTimeDisplayProps) {
  if (mode === 'instant' && !localDate && !localTime && !startAtLocal) {
    return (
      <time dateTime={isoUtc ?? undefined} className={className}>
        {formatUtcInstant(isoUtc, timezone)}
      </time>
    )
  }

  const { date, time } = formatShowDateAndTime({
    localDate,
    localTime,
    startAtLocal,
    startAtUtc: isoUtc,
    timezone,
  })

  return (
    <time dateTime={isoUtc ?? startAtLocal ?? undefined} className={className}>
      {date} · {time}
    </time>
  )
}
