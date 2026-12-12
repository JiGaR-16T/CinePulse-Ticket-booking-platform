export const AMBIENT_GLOW_PREF_KEY = 'cinepulse.ambientGlow'

export interface AmbientPalette {
  accentHex: string
  glowRgba: string
}

const DEFAULT_PALETTE: AmbientPalette = {
  accentHex: '#BE123C',
  glowRgba: 'rgba(190, 18, 60, 0.32)',
}

const paletteCache = new Map<string, AmbientPalette>()

export function isAmbientGlowEnabled(): boolean {
  if (typeof window === 'undefined') return false
  try {
    return window.localStorage.getItem(AMBIENT_GLOW_PREF_KEY) !== 'false'
  } catch {
    return true
  }
}

export function setAmbientGlowEnabled(enabled: boolean): void {
  if (typeof window === 'undefined') return
  try {
    window.localStorage.setItem(AMBIENT_GLOW_PREF_KEY, enabled ? 'true' : 'false')
  } catch {
    // Ignore storage errors
  }
}

function clampChannel(n: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, Math.round(n)))
}

function toHex(r: number, g: number, b: number): string {
  return (
    '#' +
    [r, g, b]
      .map((v) => clampChannel(v, 0, 255).toString(16).padStart(2, '0'))
      .join('')
  )
}

/**
 * Clamps RGB so luminance stays vibrant and readable against dark/light surfaces
 * while avoiding washed-out white or near-black mud.
 */
function clampVibrantColor(r: number, g: number, b: number): AmbientPalette {
  const lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255
  let factor = 1
  if (lum < 0.25) factor = 0.28 / Math.max(lum, 0.08)
  else if (lum > 0.72) factor = 0.65 / lum
  const cr = clampChannel(r * factor, 35, 230)
  const cg = clampChannel(g * factor, 30, 215)
  const cb = clampChannel(b * factor, 40, 235)
  return {
    accentHex: toHex(cr, cg, cb),
    glowRgba: `rgba(${cr}, ${cg}, ${cb}, 0.34)`,
  }
}

/**
 * Extracts a dominant vibrant palette from a same-origin poster URL (cached),
 * falling back cleanly to stored/default crimson palette if canvas/CORS fails.
 */
export async function extractAmbientPalette(
  posterUrl: string | null | undefined,
  storedAccentHex?: string | null,
): Promise<AmbientPalette> {
  if (storedAccentHex && /^#[0-9A-Fa-f]{6}$/.test(storedAccentHex)) {
    const r = Number.parseInt(storedAccentHex.slice(1, 3), 16)
    const g = Number.parseInt(storedAccentHex.slice(3, 5), 16)
    const b = Number.parseInt(storedAccentHex.slice(5, 7), 16)
    return clampVibrantColor(r, g, b)
  }
  if (!posterUrl || typeof document === 'undefined') {
    return DEFAULT_PALETTE
  }
  const clean = posterUrl.trim()
  const cached = paletteCache.get(clean)
  if (cached) return cached

  // Only attempt canvas pixel sampling on same-origin assets to avoid CORS tainting
  const isSameOrigin = clean.startsWith('/') || clean.startsWith(window.location.origin)
  if (!isSameOrigin) {
    return DEFAULT_PALETTE
  }

  return new Promise((resolve) => {
    const img = new Image()
    img.crossOrigin = 'anonymous'
    img.onload = () => {
      try {
        const canvas = document.createElement('canvas')
        canvas.width = 24
        canvas.height = 36
        const ctx = canvas.getContext('2d')
        if (!ctx) {
          resolve(DEFAULT_PALETTE)
          return
        }
        ctx.drawImage(img, 0, 0, 24, 36)
        const data = ctx.getImageData(0, 0, 24, 36).data
        let sumR = 0
        let sumG = 0
        let sumB = 0
        let count = 0
        for (let i = 0; i < data.length; i += 4) {
          const r = data[i]
          const g = data[i + 1]
          const b = data[i + 2]
          const max = Math.max(r, g, b)
          const min = Math.min(r, g, b)
          const saturation = max === 0 ? 0 : (max - min) / max
          if (saturation > 0.2 && max > 40) {
            sumR += r
            sumG += g
            sumB += b
            count++
          }
        }
        const palette =
          count > 0
            ? clampVibrantColor(sumR / count, sumG / count, sumB / count)
            : DEFAULT_PALETTE
        paletteCache.set(clean, palette)
        resolve(palette)
      } catch {
        resolve(DEFAULT_PALETTE)
      }
    }
    img.onerror = () => resolve(DEFAULT_PALETTE)
    img.src = clean
  })
}
