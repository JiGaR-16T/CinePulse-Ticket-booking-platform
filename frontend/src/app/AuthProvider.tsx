import { type ReactNode, useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import {
  configureApiClientHandlers,
  getAuthStorage,
  loginWeb,
  logoutWeb,
  refreshWebSession,
  registerUser,
  resetApiClientFailureFlag,
  setAuthStorage,
} from '../api'
import type { AuthStorage } from '../lib/storage'
import {
  CapacitorAuthStorage,
  getSharedCapacitorAuthStorage,
  isNative,
  loginMobile,
  logoutMobile,
  refreshMobileSession,
  toWebLoginShape,
} from '../platform'
import type {
  ApiError,
  LoginRequest,
  RegisterRequest,
  RegisterResponse,
  UserRole,
  WebLoginResponse,
} from '../types'
import { AuthContext, type AuthState, type LogoutOptions } from './auth-context'
import { useToast } from './toast-context'
import { cleanupPushTokenOnLogout } from '../lib/pushNotifications'

export interface AuthProviderProps {
  children: ReactNode
  storage?: AuthStorage
  skipBootRefresh?: boolean
}

export function AuthProvider({
  children,
  storage,
  skipBootRefresh = false,
}: AuthProviderProps) {
  const navigate = useNavigate()
  const { showToast } = useToast()

  const nativePlatform = isNative()
  const activeStorage =
    storage ?? (nativePlatform ? getSharedCapacitorAuthStorage() : undefined)
  const useMobileAuth =
    nativePlatform || activeStorage instanceof CapacitorAuthStorage

  if (activeStorage) {
    setAuthStorage(activeStorage)
  }

  const [state, setState] = useState<AuthState>(() => ({
    status: skipBootRefresh ? 'anonymous' : 'loading',
    user: null,
    accessToken: null,
    csrfToken: null,
  }))

  const applySession = useCallback(
    (res: WebLoginResponse) => {
      setAuthStorageIfPresent(activeStorage, res.accessToken, res.csrfToken)
      setState({
        status: 'authenticated',
        user: res.user,
        accessToken: res.accessToken,
        csrfToken: res.csrfToken,
      })
    },
    [activeStorage],
  )

  useEffect(() => {
    configureApiClientHandlers({
      onSessionRefreshed: (res) => {
        setState({
          status: 'authenticated',
          user: res.user,
          accessToken: res.accessToken,
          csrfToken: res.csrfToken,
        })
      },
      onAuthFailure: (returnPath) => {
        setState({
          status: 'anonymous',
          user: null,
          accessToken: null,
          csrfToken: null,
        })
        const isAdminPath = Boolean(returnPath && returnPath.startsWith('/admin'))
        if (isAdminPath && returnPath !== '/admin/login') {
          navigate(`/admin/login?next=${encodeURIComponent(returnPath!)}`, { replace: true })
          return
        }
        const target =
          returnPath && returnPath !== '/' && returnPath !== '/admin/login'
            ? `/login?next=${encodeURIComponent(returnPath)}`
            : '/login'
        navigate(target, { replace: true })
      },
      onUnexpectedServerError: (err: ApiError) => {
        showToast({
          title: err.title || 'Server Error',
          description: err.detail,
          variant: 'danger',
          requestId: err.requestId,
        })
      },
    })
    return () => {
      configureApiClientHandlers({})
    }
  }, [navigate, showToast])

  useEffect(() => {
    if (skipBootRefresh) {
      return
    }
    let cancelled = false
    const bootRefresh = useMobileAuth
      ? refreshMobileSession(
          activeStorage instanceof CapacitorAuthStorage
            ? activeStorage
            : getSharedCapacitorAuthStorage(),
          { skipErrorToast: true },
        ).then(toWebLoginShape)
      : refreshWebSession({ skipErrorToast: true })

    bootRefresh
      .then((res) => {
        if (!cancelled) {
          applySession(res)
        }
      })
      .catch(() => {
        if (!cancelled) {
          setState({
            status: 'anonymous',
            user: null,
            accessToken: null,
            csrfToken: null,
          })
        }
      })
    return () => {
      cancelled = true
    }
  }, [activeStorage, applySession, skipBootRefresh, useMobileAuth])

  const login = useCallback(
    async (payload: LoginRequest): Promise<WebLoginResponse> => {
      resetApiClientFailureFlag()
      if (useMobileAuth) {
        const nativeStore =
          activeStorage instanceof CapacitorAuthStorage
            ? activeStorage
            : getSharedCapacitorAuthStorage()
        const mobileRes = await loginMobile(payload, nativeStore)
        const webShape = toWebLoginShape(mobileRes)
        applySession(webShape)
        return webShape
      }
      const res = await loginWeb(payload)
      applySession(res)
      return res
    },
    [activeStorage, applySession, useMobileAuth],
  )

  const register = useCallback(async (payload: RegisterRequest): Promise<RegisterResponse> => {
    return registerUser(payload)
  }, [])

  const logout = useCallback(
    async (allSessions = false, options?: LogoutOptions): Promise<void> => {
      try {
        await cleanupPushTokenOnLogout()
      } catch {
        // Push cleanup must never block logout
      }
      try {
        if (useMobileAuth) {
          const nativeStore =
            activeStorage instanceof CapacitorAuthStorage
              ? activeStorage
              : getSharedCapacitorAuthStorage()
          await logoutMobile(nativeStore)
        } else {
          await logoutWeb(allSessions)
        }
      } catch {
        // Clear local session regardless of server failure
      } finally {
        if (activeStorage instanceof CapacitorAuthStorage) {
          await activeStorage.clearAll()
        } else {
          activeStorage?.clear()
        }
        setAuthStorageClear()
        setState({
          status: 'anonymous',
          user: null,
          accessToken: null,
          csrfToken: null,
        })
        const redirectTo = options?.redirectTo === undefined ? '/login' : options.redirectTo
        if (redirectTo) {
          navigate(redirectTo, { replace: true })
        }
      }
    },
    [activeStorage, navigate, useMobileAuth],
  )

  const hasRole = useCallback(
    (role: UserRole): boolean => state.user?.role === role,
    [state.user],
  )

  const value = useMemo(
    () => ({
      ...state,
      login,
      register,
      logout,
      hasRole,
    }),
    [state, login, register, logout, hasRole],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

function setAuthStorageIfPresent(
  customStorage: AuthStorage | undefined,
  accessToken: string,
  csrfToken: string,
): void {
  const target = customStorage ?? getAuthStorage()
  target.setSession(accessToken, csrfToken)
}

function setAuthStorageClear(): void {
  getAuthStorage().clear()
}
