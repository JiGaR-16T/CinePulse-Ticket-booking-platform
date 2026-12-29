export type ThemeId = 'cinematic-dark' | 'pure-light'

export interface ThemeDefinition {
  id: ThemeId
  name: string
  description: string
  polarity: 'dark' | 'light'
  swatches: [string, string, string]
}

export const DEFAULT_THEME_ID: ThemeId = 'cinematic-dark'
export const THEME_STORAGE_KEY = 'cinepulse.theme'

export const CINEPULSE_THEMES: readonly ThemeDefinition[] = [
  {
    id: 'cinematic-dark',
    name: 'Cinematic Dark',
    description: 'Deep black charcoal with CinePulse red & champagne gold',
    polarity: 'dark',
    swatches: ['#06070B', '#BE123C', '#F5C518'],
  },
  {
    id: 'pure-light',
    name: 'Pure Light',
    description: 'Clean daylight alabaster with coral-ruby accents',
    polarity: 'light',
    swatches: ['#F8FAFC', '#BE123C', '#0F172A'],
  },
] as const

export function isThemeId(value: string | null | undefined): value is ThemeId {
  return value === 'cinematic-dark' || value === 'pure-light'
}
