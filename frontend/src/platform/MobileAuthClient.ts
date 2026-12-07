import type { LoginRequest, MobileAuthResponse, MobileRefreshRequest, WebLoginResponse } from '../types'
import { apiClient } from '../api/client'
import type { CapacitorAuthStorage } from './CapacitorAuthStorage'

export function toWebLoginShape(res: MobileAuthResponse): WebLoginResponse {
  return {
    accessToken: res.accessToken,
    tokenType: res.tokenType,
    expiresInSec: res.expiresInSec,
    user: res.user,
    csrfToken: '',
  }
}

/**
 * Authenticates via /api/v1/mobile/auth/login (APK Origin https://localhost),
 * persisting the rotating refresh token solely in Android Keystore via CapacitorAuthStorage.
 */
export async function loginMobile(
  payload: LoginRequest,
  storage: CapacitorAuthStorage,
): Promise<MobileAuthResponse> {
  const { data } = await apiClient.post<MobileAuthResponse>('/mobile/auth/login', payload, {
    _skipAuthRefresh: true,
  } as Record<string, unknown>)
  await storage.rotateRefreshToken(data.refreshToken)
  storage.setSession(data.accessToken, null)
  return data
}

/**
 * Refreshes and rotates tokens via /api/v1/mobile/auth/refresh using the Keystore-backed
 * refresh token. Clears both Keystore and memory if refresh is rejected (401/403).
 */
export async function refreshMobileSession(
  storage: CapacitorAuthStorage,
  options?: { skipErrorToast?: boolean },
): Promise<MobileAuthResponse> {
  const refreshToken = await storage.getRefreshToken()
  if (!refreshToken) {
    storage.clear()
    throw new Error('NO_MOBILE_REFRESH_TOKEN')
  }

  const body: MobileRefreshRequest = { refreshToken }
  try {
    const { data } = await apiClient.post<MobileAuthResponse>('/mobile/auth/refresh', body, {
      _skipAuthRefresh: true,
      _skipErrorToast: options?.skipErrorToast ?? false,
    } as Record<string, unknown>)
    await storage.rotateRefreshToken(data.refreshToken)
    storage.setSession(data.accessToken, null)
    return data
  } catch (err) {
    await storage.clearAll()
    throw err
  }
}

/**
 * Revokes the Keystore-stored refresh token server-side when reachable and always wipes
 * Keystore + in-memory session storage even if the network request fails.
 */
export async function logoutMobile(storage: CapacitorAuthStorage): Promise<void> {
  try {
    const refreshToken = await storage.getRefreshToken()
    if (refreshToken) {
      const body: MobileRefreshRequest = { refreshToken }
      await apiClient.post<void>('/mobile/auth/logout', body, {
        _skipAuthRefresh: true,
        _skipErrorToast: true,
      } as Record<string, unknown>)
    }
  } catch {
    // Always wipe local Keystore + memory session even when offline or server fails
  } finally {
    await storage.clearAll()
  }
}
