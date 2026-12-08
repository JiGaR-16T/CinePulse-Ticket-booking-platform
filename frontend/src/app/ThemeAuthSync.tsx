import { useEffect, useRef } from 'react'
import { getMyPreferences, updateMyPreferences } from '../api'
import { isThemeId } from '../styles/themes'
import { useAuth } from './auth-context'
import { useTheme } from './theme-context'

/**
 * Syncs the active theme with `/api/v1/users/me/preferences` for authenticated users
 * while leaving guest `localStorage` untouched on initial boot.
 */
export function ThemeAuthSync() {
  const { status } = useAuth()
  const { themeId, setThemeId } = useTheme()
  const hydratedRef = useRef(false)
  const lastRemoteThemeRef = useRef<string | null>(null)

  useEffect(() => {
    if (status !== 'authenticated') {
      hydratedRef.current = false
      lastRemoteThemeRef.current = null
      return
    }

    const controller = new AbortController()
    getMyPreferences(controller.signal)
      .then((prefs) => {
        if (controller.signal.aborted) return
        hydratedRef.current = true
        lastRemoteThemeRef.current = prefs.themeId
        if (isThemeId(prefs.themeId) && prefs.themeId !== themeId) {
          setThemeId(prefs.themeId)
        }
      })
      .catch(() => {
        // Non-blocking fallback when preferences endpoint is unavailable
        hydratedRef.current = true
      })

    return () => controller.abort()
    // Hydrate once per authenticated transition
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status])

  useEffect(() => {
    if (status !== 'authenticated' || !hydratedRef.current) return
    if (lastRemoteThemeRef.current === themeId) return
    lastRemoteThemeRef.current = themeId
    updateMyPreferences({ themeId }).catch(() => {
      // Non-blocking fallback
    })
  }, [status, themeId])

  return null
}
