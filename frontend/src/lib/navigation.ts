/**
 * Validates post-auth redirect targets strictly to internal app routes, blocking
 * protocol-relative (`//evil.com`), backslash (`/\evil.com`), or external URLs.
 */
export function sanitizeNextPath(
  rawNext: string | null | undefined,
  fallback = '/',
): string {
  if (!rawNext || typeof rawNext !== 'string') {
    return fallback
  }
  const trimmed = rawNext.trim()
  if (!trimmed.startsWith('/') || trimmed.startsWith('//') || trimmed.includes('\\')) {
    return fallback
  }
  try {
    const parsed = new URL(trimmed, 'https://cinepulse.internal')
    if (parsed.origin !== 'https://cinepulse.internal') {
      return fallback
    }
    const clean = `${parsed.pathname}${parsed.search}${parsed.hash}`
    if (
      clean.startsWith('/login') ||
      clean.startsWith('/register') ||
      clean.startsWith('/admin/login')
    ) {
      return fallback
    }
    return clean
  } catch {
    return fallback
  }
}

export function extractSafeNextTarget(
  search: string,
  stateFrom: unknown,
  fallback = '/',
): string {
  const params = new URLSearchParams(search)
  const queryNext = params.get('next')
  if (queryNext) {
    return sanitizeNextPath(queryNext, fallback)
  }
  if (
    stateFrom &&
    typeof stateFrom === 'object' &&
    'from' in stateFrom &&
    typeof (stateFrom as { from: unknown }).from === 'string'
  ) {
    return sanitizeNextPath((stateFrom as { from: string }).from, fallback)
  }
  return fallback
}
