import { type DependencyList, useCallback, useEffect, useRef, useState } from 'react'
import { normalizeApiError } from '../lib/errors'
import type { ApiError } from '../types'

export interface UseAsyncOptions {
  enabled?: boolean
}

export interface UseAsyncResult<T> {
  data: T | null
  error: ApiError | null
  loading: boolean
  refetch: () => void
}

export function useAsync<T>(
  fetcher: (signal: AbortSignal) => Promise<T>,
  deps: DependencyList,
  options: UseAsyncOptions = {},
): UseAsyncResult<T> {
  const enabled = options.enabled ?? true
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const [loading, setLoading] = useState<boolean>(enabled)
  const [reloadTick, setReloadTick] = useState(0)
  const fetcherRef = useRef(fetcher)

  useEffect(() => {
    fetcherRef.current = fetcher
  }, [fetcher])

  const refetch = useCallback(() => {
    setReloadTick((tick) => tick + 1)
  }, [])

  useEffect(() => {
    const controller = new AbortController()

    if (!enabled) {
      Promise.resolve().then(() => {
        if (!controller.signal.aborted) {
          setLoading(false)
        }
      })
      return () => {
        controller.abort()
      }
    }

    Promise.resolve()
      .then(() => {
        if (controller.signal.aborted) {
          return undefined
        }
        setLoading(true)
        setError(null)
        return fetcherRef.current(controller.signal)
      })
      .then((result) => {
        if (result !== undefined && !controller.signal.aborted) {
          setData(result)
          setLoading(false)
        }
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) {
          return
        }
        setError(normalizeApiError(err))
        setLoading(false)
      })

    return () => {
      controller.abort()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled, reloadTick, ...deps])

  return { data, error, loading: enabled ? loading : false, refetch }
}
