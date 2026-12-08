import { createContext, useContext } from 'react'
import { CINEPULSE_THEMES, DEFAULT_THEME_ID, type ThemeDefinition, type ThemeId } from '../styles/themes'

export interface ThemeContextValue {
  themeId: ThemeId
  theme: ThemeDefinition
  themes: readonly ThemeDefinition[]
  setThemeId: (next: ThemeId) => void
  toggleLightDark: () => void
}

const FALLBACK_THEME_CONTEXT: ThemeContextValue = {
  themeId: DEFAULT_THEME_ID,
  theme: CINEPULSE_THEMES[0],
  themes: CINEPULSE_THEMES,
  setThemeId: () => {},
  toggleLightDark: () => {},
}

export const ThemeContext = createContext<ThemeContextValue | null>(null)

export function useTheme(): ThemeContextValue {
  return useContext(ThemeContext) ?? FALLBACK_THEME_CONTEXT
}
