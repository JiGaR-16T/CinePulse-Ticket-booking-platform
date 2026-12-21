import axios, { type AxiosInstance, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import { normalizeApiError } from '../lib/errors'
import { readCookie } from '../lib/format'
import { type AuthStorage, WebAuthStorage } from '../lib/storage'
import {
  CapacitorAuthStorage,
  getSharedCapacitorAuthStorage,
  isNative,
  refreshMobileSession,
  toWebLoginShape,
} from '../platform'
import type { ApiError, WebLoginResponse } from '../types'

interface RetryableRequestConfig extends InternalAxiosRequestConfig {
  _retry?: boolean
  _skipAuthRefresh?: boolean
  _skipErrorToast?: boolean
}

export interface ApiClientHandlers {
  onSessionRefreshed?: (session: WebLoginResponse) => void
  onAuthFailure?: (returnPath: string) => void
  onUnexpectedServerError?: (error: ApiError) => void
}

export const XSRF_COOKIE_NAME = 'XSRF-TOKEN'
export const XSRF_HEADER_NAME = 'X-XSRF-TOKEN'

const apiBaseUrl =
  (import.meta.env.VITE_API_BASE_URL as string | undefined)?.trim() || '/api/v1'

let activeAuthStorage: AuthStorage = new WebAuthStorage()
let clientHandlers: ApiClientHandlers = {}
let refreshInFlight: Promise<WebLoginResponse> | null = null
let failureNotifiedForCurrentCycle = false

export function setAuthStorage(storage: AuthStorage): void {
  activeAuthStorage = storage
}

export function getAuthStorage(): AuthStorage {
  return activeAuthStorage
}

export function configureApiClientHandlers(handlers: ApiClientHandlers): void {
  clientHandlers = handlers
}

export function resetApiClientFailureFlag(): void {
  failureNotifiedForCurrentCycle = false
}

export function resolveCsrfToken(): string | null {
  const inMemory = activeAuthStorage.getCsrfToken()
  if (inMemory && inMemory.trim().length > 0) {
    return inMemory
  }
  return readCookie(XSRF_COOKIE_NAME)
}

function isPublicAuthPath(url: string | undefined): boolean {
  if (!url) return false
  return (
    url.includes('/users/login') ||
    url.includes('/users/register') ||
    url.includes('/users/refresh') ||
    url.includes('/users/logout') ||
    url.includes('/users/forgot-password') ||
    url.includes('/users/reset-password') ||
    url.includes('/mobile/auth/')
  )
}

function needsCsrfHeader(url: string | undefined): boolean {
  if (!url) return false
  return url.includes('/users/refresh') || url.includes('/users/logout')
}

function currentReturnPath(): string {
  if (typeof window === 'undefined') return '/'
  const path = `${window.location.pathname}${window.location.search}`
  if (path.startsWith('/login') || path.startsWith('/register')) {
    return '/'
  }
  return path || '/'
}

export const apiClient: AxiosInstance = axios.create({
  baseURL: apiBaseUrl,
  timeout: 15000,
  withCredentials: !isNative(),
  withXSRFToken: false,
  xsrfCookieName: '',
  xsrfHeaderName: '',
  headers: {
    Accept: 'application/json',
  },
})

apiClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const url = config.url

  if (isNative() || activeAuthStorage instanceof CapacitorAuthStorage) {
    config.withCredentials = false
  }

  if (!isPublicAuthPath(url)) {
    const token = activeAuthStorage.getAccessToken()
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
  }

  if (!isNative() && !(activeAuthStorage instanceof CapacitorAuthStorage) && needsCsrfHeader(url)) {
    const csrf = resolveCsrfToken()
    if (csrf) {
      config.headers[XSRF_HEADER_NAME] = csrf
    }
  }

  return config
})

export async function performWebRefresh(options?: {
  skipErrorToast?: boolean
}): Promise<WebLoginResponse> {
  if (!refreshInFlight) {
    if (activeAuthStorage instanceof CapacitorAuthStorage || isNative()) {
      const nativeStorage =
        activeAuthStorage instanceof CapacitorAuthStorage
          ? activeAuthStorage
          : getSharedCapacitorAuthStorage()
      refreshInFlight = refreshMobileSession(nativeStorage, options)
        .then((res) => {
          const webShape = toWebLoginShape(res)
          failureNotifiedForCurrentCycle = false
          clientHandlers.onSessionRefreshed?.(webShape)
          return webShape
        })
        .finally(() => {
          refreshInFlight = null
        })
      return refreshInFlight
    }

    const config: AxiosRequestConfig & {
      _skipAuthRefresh: boolean
      _skipErrorToast: boolean
    } = {
      _skipAuthRefresh: true,
      _skipErrorToast: options?.skipErrorToast ?? false,
    }
    refreshInFlight = apiClient
      .post<WebLoginResponse>('/users/refresh', null, config)
      .then((res) => {
        activeAuthStorage.setSession(res.data.accessToken, res.data.csrfToken)
        failureNotifiedForCurrentCycle = false
        clientHandlers.onSessionRefreshed?.(res.data)
        return res.data
      })
      .finally(() => {
        refreshInFlight = null
      })
  }
  return refreshInFlight
}

apiClient.interceptors.response.use(
  (response) => {
    const ct = String(response.headers?.['content-type'] ?? '').toLowerCase()
    if (
      ct.includes('text/html') ||
      (typeof response.data === 'string' && /^\s*<!doctype|^\s*<html/i.test(response.data))
    ) {
      const err: ApiError = {
        status: 503,
        code: 'BACKEND_UNAVAILABLE',
        title: 'Backend API Unavailable',
        detail:
          'The backend API server is not connected to this deployment yet. Configure VITE_API_BASE_URL to your live backend URL.',
        errors: [],
        isNetworkError: true,
      }
      return Promise.reject(err)
    }
    return response
  },
  async (error: unknown) => {
    if (axios.isAxiosError(error) && error.config) {
      const originalRequest = error.config as RetryableRequestConfig
      const status = error.response?.status

      if (
        status === 401 &&
        !originalRequest._retry &&
        !originalRequest._skipAuthRefresh &&
        !isPublicAuthPath(originalRequest.url)
      ) {
        originalRequest._retry = true
        const sentAuth = originalRequest.headers?.Authorization
        const currentAccess = activeAuthStorage.getAccessToken()
        if (
          typeof sentAuth === 'string' &&
          sentAuth.startsWith('Bearer ') &&
          currentAccess &&
          sentAuth !== `Bearer ${currentAccess}`
        ) {
          originalRequest.headers.Authorization = `Bearer ${currentAccess}`
          return apiClient(originalRequest)
        }
        try {
          const refreshed = await performWebRefresh({ skipErrorToast: true })
          originalRequest.headers.Authorization = `Bearer ${refreshed.accessToken}`
          return apiClient(originalRequest)
        } catch (refreshError) {
          if (activeAuthStorage instanceof CapacitorAuthStorage) {
            await activeAuthStorage.clearAll()
          } else {
            activeAuthStorage.clear()
          }
          if (!failureNotifiedForCurrentCycle) {
            failureNotifiedForCurrentCycle = true
            clientHandlers.onAuthFailure?.(currentReturnPath())
          }
          return Promise.reject(normalizeApiError(refreshError))
        }
      }

      const normalized = normalizeApiError(error)
      if (!originalRequest._skipErrorToast && (normalized.status >= 500 || normalized.isNetworkError)) {
        clientHandlers.onUnexpectedServerError?.(normalized)
      }
      return Promise.reject(normalized)
    }

    const normalized = normalizeApiError(error)
    if (normalized.status >= 500 || normalized.isNetworkError) {
      clientHandlers.onUnexpectedServerError?.(normalized)
    }
    return Promise.reject(normalized)
  },
)

export function compactParams<T extends object>(params: T): Record<string, string | number | boolean> {
  const out: Record<string, string | number | boolean> = {}
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') {
      out[key] = value as string | number | boolean
    }
  }
  return out
}
