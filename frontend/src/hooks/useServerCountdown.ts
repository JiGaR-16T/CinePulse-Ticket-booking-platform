import { useEffect, useState } from 'react'
import { computeRemainingSeconds } from '../lib/date'

export interface ServerCountdownState {
  remainingSeconds: number
  expired: boolean
}

export function useServerCountdown(
  holdExpiresAt: string | null | undefined,
  serverTime: string | null | undefined,
): ServerCountdownState {
  const key = `${holdExpiresAt ?? ''}|${serverTime ?? ''}`
  const [elapsedState, setElapsedState] = useState<{ key: string; elapsedMs: number }>({
    key,
    elapsedMs: 0,
  })

  const elapsedMs = elapsedState.key === key ? elapsedState.elapsedMs : 0
  const remainingSeconds = computeRemainingSeconds(holdExpiresAt, serverTime, elapsedMs)
  const expired = remainingSeconds <= 0

  useEffect(() => {
    if (!holdExpiresAt || !serverTime) {
      return
    }
    const startedAtMs = Date.now()
    const initialRemaining = computeRemainingSeconds(holdExpiresAt, serverTime, 0)
    if (initialRemaining <= 0) {
      return
    }

    const timer = window.setInterval(() => {
      const nextElapsedMs = Date.now() - startedAtMs
      setElapsedState({ key, elapsedMs: nextElapsedMs })
      if (computeRemainingSeconds(holdExpiresAt, serverTime, nextElapsedMs) <= 0) {
        window.clearInterval(timer)
      }
    }, 1000)

    return () => {
      window.clearInterval(timer)
    }
  }, [holdExpiresAt, serverTime, key])

  return { remainingSeconds, expired }
}
