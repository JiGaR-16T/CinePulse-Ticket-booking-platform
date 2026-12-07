import type {
  LoginRequest,
  MobileAuthResponse,
  MobileRefreshRequest,
} from '../types'
import { apiClient } from './client'

/** Mobile APK auth API module (Capacitor adapter wired in Prompt #22). */
export async function loginMobile(payload: LoginRequest): Promise<MobileAuthResponse> {
  const { data } = await apiClient.post<MobileAuthResponse>('/mobile/auth/login', payload)
  return data
}

export async function refreshMobile(
  payload: MobileRefreshRequest,
): Promise<MobileAuthResponse> {
  const { data } = await apiClient.post<MobileAuthResponse>(
    '/mobile/auth/refresh',
    payload,
  )
  return data
}

export async function logoutMobile(payload: MobileRefreshRequest): Promise<void> {
  await apiClient.post<void>('/mobile/auth/logout', payload)
}
