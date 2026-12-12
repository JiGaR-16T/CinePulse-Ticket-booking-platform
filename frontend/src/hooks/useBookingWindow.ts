import { useEffect, useMemo, useState } from 'react'
import { getBookingWindow } from '../api/catalog'
import {
  buildBookingWindowDates,
  buildDateStripOptions,
  DEFAULT_BOOKING_WINDOW_DAYS,
  type DateStripOption,
} from '../lib/date'
import type { BookingWindowDto } from '../types'

let cachedWindow: BookingWindowDto | null = null

export function useBookingWindow(timeZone = 'Asia/Kolkata'): {
  windowConfig: BookingWindowDto
  dates: DateStripOption[]
  loading: boolean
} {
  const [windowConfig, setWindowConfig] = useState<BookingWindowDto>(() => {
    if (cachedWindow) return cachedWindow
    const fallback = buildDateStripOptions(DEFAULT_BOOKING_WINDOW_DAYS, timeZone)
    return {
      days: fallback.length,
      firstDate: fallback[0]?.dateIso ?? '',
      lastDate: fallback[fallback.length - 1]?.dateIso ?? '',
    }
  })
  const [loading, setLoading] = useState(!cachedWindow)

  useEffect(() => {
    if (cachedWindow) {
      return
    }
    const controller = new AbortController()
    getBookingWindow(controller.signal)
      .then((dto) => {
        cachedWindow = dto
        setWindowConfig(dto)
      })
      .catch(() => {
        // Safe fallback to default 15-day window when offline
      })
      .finally(() => {
        setLoading(false)
      })
    return () => controller.abort()
  }, [])

  const dates = useMemo(() => {
    if (windowConfig.firstDate && windowConfig.days > 0) {
      return buildBookingWindowDates(windowConfig.firstDate, windowConfig.days, timeZone)
    }
    return buildDateStripOptions(DEFAULT_BOOKING_WINDOW_DAYS, timeZone)
  }, [windowConfig.days, windowConfig.firstDate, timeZone])

  return { windowConfig, dates, loading }
}
