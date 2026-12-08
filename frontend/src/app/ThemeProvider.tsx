import { type ReactNode, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  CINEPULSE_THEMES,
  DEFAULT_THEME_ID,
  isThemeId,
  THEME_STORAGE_KEY,
  type ThemeId,
} from '../styles/themes'
import { ThemeContext } from './theme-context'

function readInitialTheme(): ThemeId {
  if (typeof document !== 'undefined') {
    const attr = document.documentElement.getAttribute('data-theme')
    if (isThemeId(attr)) return attr
  }
  try {
    const saved = window.localStorage.getItem(THEME_STORAGE_KEY)
    if (isThemeId(saved)) return saved
  } catch {
    // Ignore storage access errors
  }
  return DEFAULT_THEME_ID
}

export function ThemeProvider({ children }: { children: ReactNode }) {
  const [themeId, setThemeIdState] = useState<ThemeId>(readInitialTheme)
  const lastDarkThemeRef = useRef<ThemeId>(
    themeId === 'pure-light' ? DEFAULT_THEME_ID : themeId,
  )

  useEffect(() => {
    if (typeof document !== 'undefined') {
      document.documentElement.setAttribute('data-theme', themeId)
    }
    if (themeId !== 'pure-light') {
      lastDarkThemeRef.current = themeId
    }
  }, [themeId])

  const persistTheme = (next: ThemeId) => {
    try {
      window.localStorage.setItem(THEME_STORAGE_KEY, next)
    } catch {
      // Ignore storage failures
    }
  }

  const setThemeId = useCallback((next: ThemeId) => {
    setThemeIdState(next)
    persistTheme(next)
  }, [])

  const toggleLightDark = useCallback(() => {
    setThemeIdState((curr) => {
      const next = curr === 'pure-light' ? lastDarkThemeRef.current : 'pure-light'
      persistTheme(next)
      return next
    })
  }, [])

  const theme = useMemo(
    () => CINEPULSE_THEMES.find((t) => t.id === themeId) ?? CINEPULSE_THEMES[0],
    [themeId],
  )

  const value = useMemo(
    () => ({
      themeId,
      theme,
      themes: CINEPULSE_THEMES,
      setThemeId,
      toggleLightDark,
    }),
    [themeId, theme, setThemeId, toggleLightDark],
  )

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>
}
