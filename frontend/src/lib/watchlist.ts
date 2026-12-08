import { useCallback, useEffect, useState } from 'react'

const WATCHLIST_KEY = 'cinepulse.watchlist'
const REMINDERS_KEY = 'cinepulse.reminders'
const SYNC_EVENT = 'cinepulse:watchlist-sync'

function readIdSet(key: string): number[] {
  try {
    const raw = window.localStorage.getItem(key)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return parsed.filter((id): id is number => typeof id === 'number' && id > 0)
  } catch {
    return []
  }
}

function writeIdSet(key: string, ids: number[]) {
  try {
    window.localStorage.setItem(key, JSON.stringify(ids))
    window.dispatchEvent(new CustomEvent(SYNC_EVENT))
  } catch {
    // Ignore storage quota errors
  }
}

export function useWatchlist() {
  const [ids, setIds] = useState<number[]>(() => readIdSet(WATCHLIST_KEY))

  useEffect(() => {
    const sync = () => setIds(readIdSet(WATCHLIST_KEY))
    window.addEventListener(SYNC_EVENT, sync)
    window.addEventListener('storage', sync)
    return () => {
      window.removeEventListener(SYNC_EVENT, sync)
      window.removeEventListener('storage', sync)
    }
  }, [])

  const isSaved = useCallback((movieId: number) => ids.includes(movieId), [ids])

  const toggle = useCallback((movieId: number): boolean => {
    const current = readIdSet(WATCHLIST_KEY)
    const exists = current.includes(movieId)
    const next = exists ? current.filter((id) => id !== movieId) : [movieId, ...current]
    writeIdSet(WATCHLIST_KEY, next)
    setIds(next)
    return !exists
  }, [])

  return { ids, isSaved, toggle }
}

export function useReleaseReminders() {
  const [ids, setIds] = useState<number[]>(() => readIdSet(REMINDERS_KEY))

  useEffect(() => {
    const sync = () => setIds(readIdSet(REMINDERS_KEY))
    window.addEventListener(SYNC_EVENT, sync)
    window.addEventListener('storage', sync)
    return () => {
      window.removeEventListener(SYNC_EVENT, sync)
      window.removeEventListener('storage', sync)
    }
  }, [])

  const isReminded = useCallback((movieId: number) => ids.includes(movieId), [ids])

  const toggleReminder = useCallback((movieId: number): boolean => {
    const current = readIdSet(REMINDERS_KEY)
    const exists = current.includes(movieId)
    const next = exists ? current.filter((id) => id !== movieId) : [movieId, ...current]
    writeIdSet(REMINDERS_KEY, next)
    setIds(next)
    return !exists
  }, [])

  return { ids, isReminded, toggleReminder }
}
