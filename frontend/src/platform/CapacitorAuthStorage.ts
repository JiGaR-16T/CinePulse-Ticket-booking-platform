import type { SecureStoragePlugin } from '@aparajita/capacitor-secure-storage'
import type { AuthStorage } from '../lib/storage'

const KEY_PREFIX = 'cinepulse_auth_'
const REFRESH_TOKEN_KEY = 'refresh_token'
const REFRESH_TOKEN_STAGING_KEY = 'refresh_token_next'

export type SecureStorageLike = Pick<
  SecureStoragePlugin,
  'setKeyPrefix' | 'getItem' | 'setItem' | 'removeItem'
>

export interface CapacitorAuthStorageOptions {
  secureStorage?: SecureStorageLike
}

async function resolveDefaultSecureStorage(): Promise<SecureStorageLike> {
  const { SecureStorage } = await import('@aparajita/capacitor-secure-storage')
  return {
    setKeyPrefix: (prefix: string) => SecureStorage.setKeyPrefix(prefix),
    getItem: (key: string) => SecureStorage.getItem(key),
    setItem: (key: string, value: string) => SecureStorage.setItem(key, value),
    removeItem: (key: string) => SecureStorage.removeItem(key),
  }
}

/**
 * Native Android Keystore-backed session store (AES-GCM via @aparajita/capacitor-secure-storage).
 * Keeps accessToken strictly in JS memory, uses no cookies or CSRF tokens, and persists ONLY
 * the rotating refresh token in native encrypted Keystore storage using a crash-safe two-phase write.
 */
export class CapacitorAuthStorage implements AuthStorage {
  private accessToken: string | null = null
  private prefixApplied = false
  private readonly customStore?: SecureStorageLike

  constructor(options: CapacitorAuthStorageOptions = {}) {
    this.customStore = options.secureStorage
  }

  getAccessToken(): string | null {
    return this.accessToken
  }

  getCsrfToken(): string | null {
    return null
  }

  setSession(accessToken: string, csrfToken?: string | null): void {
    void csrfToken
    this.accessToken = accessToken
  }

  clear(): void {
    this.accessToken = null
  }

  private async getStore(): Promise<SecureStorageLike> {
    const store = this.customStore ?? (await resolveDefaultSecureStorage())
    if (!this.prefixApplied) {
      await store.setKeyPrefix(KEY_PREFIX)
      this.prefixApplied = true
    }
    return store
  }

  /**
   * Reads the durable refresh token. If an app kill/crash interrupted the previous rotation after
   * staging the rotated token, promotes the staged token before returning it.
   */
  async getRefreshToken(): Promise<string | null> {
    try {
      const store = await this.getStore()
      const staged = await store.getItem(REFRESH_TOKEN_STAGING_KEY)
      if (staged && staged.trim().length > 0) {
        const cleanStaged = staged.trim()
        await store.setItem(REFRESH_TOKEN_KEY, cleanStaged)
        await store.removeItem(REFRESH_TOKEN_STAGING_KEY)
        return cleanStaged
      }
      const primary = await store.getItem(REFRESH_TOKEN_KEY)
      return primary && primary.trim().length > 0 ? primary.trim() : null
    } catch {
      return null
    }
  }

  /**
   * Crash-safe rotation write: writes the new refresh token into staging first before replacing
   * the primary slot so an interruption between Keystore writes always leaves a valid token.
   */
  async rotateRefreshToken(newRefreshToken: string): Promise<void> {
    const clean = newRefreshToken.trim()
    if (!clean) {
      throw new Error('Refusing to persist empty refresh token')
    }
    const store = await this.getStore()
    await store.setItem(REFRESH_TOKEN_STAGING_KEY, clean)
    await store.setItem(REFRESH_TOKEN_KEY, clean)
    await store.removeItem(REFRESH_TOKEN_STAGING_KEY)
  }

  async clearAll(): Promise<void> {
    this.clear()
    try {
      const store = await this.getStore()
      await Promise.allSettled([
        store.removeItem(REFRESH_TOKEN_KEY),
        store.removeItem(REFRESH_TOKEN_STAGING_KEY),
      ])
    } catch {
      // Best-effort clear so callers never fail logout cleanup
    }
  }
}

let sharedNativeStorage: CapacitorAuthStorage | null = null

export function getSharedCapacitorAuthStorage(): CapacitorAuthStorage {
  if (!sharedNativeStorage) {
    sharedNativeStorage = new CapacitorAuthStorage()
  }
  return sharedNativeStorage
}
