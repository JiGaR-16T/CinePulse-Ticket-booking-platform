export type ThemeId =
  | 'cinematic-dark'
  | 'midnight-cinema'
  | 'cinema-red'
  | 'royal-gold'
  | 'electric-purple'
  | 'ocean-blue'
  | 'emerald-night'
  | 'sunset-glow'
  | 'pure-light'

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
    id: 'midnight-cinema',
    name: 'Midnight Cinema',
    description: 'Deep navy slate with crimson & electric sky accents',
    polarity: 'dark',
    swatches: ['#090D16', '#BE123C', '#38BDF8'],
  },
  {
    id: 'cinema-red',
    name: 'Cinema Red',
    description: 'Velvet obsidian with deep crimson & rose highlights',
    polarity: 'dark',
    swatches: ['#0D090B', '#BE123C', '#FB7185'],
  },
  {
    id: 'royal-gold',
    name: 'Royal Gold',
    description: 'Regal obsidian with warm amber-gold accents',
    polarity: 'dark',
    swatches: ['#0E0C07', '#B45309', '#FBBF24'],
  },
  {
    id: 'electric-purple',
    name: 'Electric Purple',
    description: 'Deep violet night with amethyst & neon lavender',
    polarity: 'dark',
    swatches: ['#0B0718', '#7E22CE', '#C084FC'],
  },
  {
    id: 'ocean-blue',
    name: 'Ocean Blue',
    description: 'Abyssal navy with deep cerulean & sky cyan',
    polarity: 'dark',
    swatches: ['#06111F', '#0369A1', '#38BDF8'],
  },
  {
    id: 'emerald-night',
    name: 'Emerald Night',
    description: 'Forest obsidian with emerald & mint highlights',
    polarity: 'dark',
    swatches: ['#05130E', '#047857', '#34D399'],
  },
  {
    id: 'sunset-glow',
    name: 'Sunset Glow',
    description: 'Warm espresso dark with burnt-amber & tangerine',
    polarity: 'dark',
    swatches: ['#140B09', '#C2410C', '#FB923C'],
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
  return Boolean(value && CINEPULSE_THEMES.some((t) => t.id === value))
}
