import { useCallback, useMemo } from 'react'
import { useSearchParams } from 'react-router-dom'

export interface UseAdminListOptions<T extends Record<string, string | undefined>> {
  defaults: T
  defaultSize?: number
  maxSize?: number
}

export interface UseAdminListResult<T extends Record<string, string | undefined>> {
  filters: T
  page: number
  size: number
  setFilter: (key: keyof T, value: string | undefined) => void
  setFilters: (patch: Partial<T>) => void
  setPage: (nextPage: number) => void
  resetFilters: () => void
}

/**
 * Persists admin table pagination and filter state in the URL query string so deep links,
 * browser back/forward navigation, and refreshes retain exact filter criteria.
 */
export function useAdminList<T extends Record<string, string | undefined>>({
  defaults,
  defaultSize = 12,
  maxSize = 50,
}: UseAdminListOptions<T>): UseAdminListResult<T> {
  const [searchParams, setSearchParams] = useSearchParams()

  const page = useMemo(() => {
    const raw = Number.parseInt(searchParams.get('page') ?? '0', 10)
    return Number.isFinite(raw) && raw >= 0 ? raw : 0
  }, [searchParams])

  const size = useMemo(() => {
    const raw = Number.parseInt(searchParams.get('size') ?? String(defaultSize), 10)
    if (!Number.isFinite(raw) || raw < 1) return defaultSize
    return Math.min(raw, maxSize)
  }, [searchParams, defaultSize, maxSize])

  const filters = useMemo(() => {
    const out = { ...defaults }
    for (const key of Object.keys(defaults) as (keyof T)[]) {
      const value = searchParams.get(String(key))
      out[key] = (value !== null ? value : defaults[key]) as T[keyof T]
    }
    return out
  }, [defaults, searchParams])

  const setFilters = useCallback(
    (patch: Partial<T>) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev)
          for (const [k, v] of Object.entries(patch)) {
            if (v === undefined || v === '') {
              next.delete(k)
            } else {
              next.set(k, v)
            }
          }
          next.set('page', '0')
          return next
        },
        { replace: true },
      )
    },
    [setSearchParams],
  )

  const setFilter = useCallback(
    (key: keyof T, value: string | undefined) => {
      setFilters({ [key]: value } as Partial<T>)
    },
    [setFilters],
  )

  const setPage = useCallback(
    (nextPage: number) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev)
          next.set('page', String(Math.max(0, nextPage)))
          return next
        },
        { replace: true },
      )
    },
    [setSearchParams],
  )

  const resetFilters = useCallback(() => {
    setSearchParams(
      () => {
        const next = new URLSearchParams()
        for (const [k, v] of Object.entries(defaults)) {
          if (v !== undefined && v !== '') {
            next.set(k, v)
          }
        }
        return next
      },
      { replace: true },
    )
  }, [defaults, setSearchParams])

  return { filters, page, size, setFilter, setFilters, setPage, resetFilters }
}
