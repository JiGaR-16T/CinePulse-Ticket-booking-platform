import { describe, expect, it } from 'vitest'
import { formatShowDateAndTime, formatUtcInstant } from '../lib/date'

describe('IST date formatting (DD MMM YYYY, hh:mm AM/PM)', () => {
  it('formats UTC instants to IST without shifting', () => {
    // 2026-12-31T10:10:00Z === 2026-12-31 15:40 IST === 31 Dec 2026, 03:40 PM
    expect(formatUtcInstant('2026-12-31T10:10:00Z', 'Asia/Kolkata')).toBe(
      '31 Dec 2026, 03:40 PM',
    )
  })

  it('formats wall-clock localDate and localTime directly without timezone shift', () => {
    expect(
      formatShowDateAndTime({
        localDate: '2026-12-31',
        localTime: '15:40',
        timezone: 'Asia/Kolkata',
      }),
    ).toEqual({
      date: '31 Dec 2026',
      time: '03:40 PM',
    })
  })

  it('formats startAtLocal ISO string without shifting from IST', () => {
    expect(
      formatShowDateAndTime({
        startAtLocal: '2026-12-31T15:40:00+05:30',
        timezone: 'Asia/Kolkata',
      }),
    ).toEqual({
      date: '31 Dec 2026',
      time: '03:40 PM',
    })
  })
})
