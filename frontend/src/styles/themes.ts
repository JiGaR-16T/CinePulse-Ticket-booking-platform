export type ThemeId =
  | 'midnight-cinema'
  | 'pure-light'
  | 'royal-gold'

export interface ThemeDefinition {
  id: ThemeId
  name: string
  description: string
  polarity: 'dark' | 'light'
  swatches: [string, string, string]
}

export const DEFAULT_THEME_ID: ThemeId = 'midnight-cinema'
export const THEME_STORAGE_KEY = 'cinepulse.theme'

export const CINEPULSE_THEMES: readonly ThemeDefinition[] = [
  {
    id: 'midnight-cinema',
    name: 'Midnight Cinema',
    description: 'Deep navy slate with crimson & electric sky accents',
    polarity: 'dark',
    swatches: ['#090D16', '#BE123C', '#38BDF8'],
  },
  {
    id: 'pure-light',
    name: 'Pure Light',
    description: 'Clean daylight alabaster with coral-ruby accents',
    polarity: 'light',
    swatches: ['#F8FAFC', '#BE123C', '#0F172A'],
  },
  {
    id: 'royal-gold',
    name: 'Royal Gold',
    description: 'Regal obsidian with warm amber-gold accents',
    polarity: 'dark',
    swatches: ['#0E0C07', '#B45309', '#FBBF24'],
  },
] as const

export function isThemeId(value: string | null | undefined): value is ThemeId {
  return Boolean(value && CINEPULSE_THEMES.some((t) => t.id === value))
}
