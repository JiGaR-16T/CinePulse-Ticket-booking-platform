export interface AuthStorage {
  getAccessToken(): string | null
  getCsrfToken(): string | null
  setSession(accessToken: string, csrfToken?: string | null): void
  clear(): void
}

/**
 * Memory-only auth token store for web browsers (never writes accessToken or refreshToken
 * into localStorage, sessionStorage, or JS cookies).
 */
export class WebAuthStorage implements AuthStorage {
  private accessToken: string | null = null
  private csrfToken: string | null = null

  getAccessToken(): string | null {
    return this.accessToken
  }

  getCsrfToken(): string | null {
    return this.csrfToken
  }

  setSession(accessToken: string, csrfToken?: string | null): void {
    this.accessToken = accessToken
    if (csrfToken !== undefined) {
      this.csrfToken = csrfToken
    }
  }

  clear(): void {
    this.accessToken = null
    this.csrfToken = null
  }
}

export interface SelectedCity {
  id: number
  name: string
  state: string
}

export const CITY_STORAGE_KEY = 'cinepulse_selected_city'

export function loadPersistedCity(): SelectedCity | null {
  if (typeof window === 'undefined' || !window.localStorage) {
    return null
  }
  try {
    const raw = window.localStorage.getItem(CITY_STORAGE_KEY)
    if (!raw) return null
    const parsed: unknown = JSON.parse(raw)
    if (
      parsed &&
      typeof parsed === 'object' &&
      'id' in parsed &&
      'name' in parsed &&
      'state' in parsed
    ) {
      const { id, name, state } = parsed as { id: unknown; name: unknown; state: unknown }
      if (
        typeof id === 'number' &&
        Number.isInteger(id) &&
        id > 0 &&
        typeof name === 'string' &&
        name.trim().length > 0 &&
        typeof state === 'string' &&
        state.trim().length > 0
      ) {
        return { id, name: name.trim(), state: state.trim() }
      }
    }
    window.localStorage.removeItem(CITY_STORAGE_KEY)
    return null
  } catch {
    try {
      window.localStorage.removeItem(CITY_STORAGE_KEY)
    } catch {
      // ignore storage errors in restricted environments
    }
    return null
  }
}

export function savePersistedCity(city: SelectedCity | null): void {
  if (typeof window === 'undefined' || !window.localStorage) {
    return
  }
  try {
    if (city === null) {
      window.localStorage.removeItem(CITY_STORAGE_KEY)
    } else {
      window.localStorage.setItem(CITY_STORAGE_KEY, JSON.stringify(city))
    }
  } catch {
    // ignore storage quota errors
  }
}
