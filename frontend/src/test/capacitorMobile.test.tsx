import { act, render, screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { StrictMode } from 'react'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  apiClient,
  configureApiClientHandlers,
  getAuthStorage,
  getMyBookings,
  resetApiClientFailureFlag,
  setAuthStorage,
} from '../api'
import { AuthProvider } from '../app/AuthProvider'
import { useAuth } from '../app/auth-context'
import { ToastProvider } from '../app/ToastProvider'
import { CityProvider } from '../app/CityProvider'
import { Modal } from '../components/ui/Modal'
import { WebAuthStorage } from '../lib/storage'
import {
  CapacitorAuthStorage,
  CapacitorBackHandler,
  initNativeStatusBar,
  loginMobile,
  logoutMobile,
  prepareScannerCameraAccess,
  refreshMobileSession,
  type CapacitorAppPluginLike,
  type SecureStorageLike,
  type StatusBarPluginLike,
} from '../platform'
import * as platformModule from '../platform/platform'
import { server } from './mswServer'

function createInMemorySecureStorageMock(options?: {
  crashBeforePrimaryOverwriteOnKeyNext?: boolean
}): {
  plugin: SecureStorageLike
  backingMap: Map<string, string>
  ops: string[]
} {
  let prefix = 'capacitor-storage_'
  const backingMap = new Map<string, string>()
  const ops: string[] = []
  let crashedOnce = false

  const plugin: SecureStorageLike = {
    setKeyPrefix: vi.fn(async (nextPrefix: string) => {
      prefix = nextPrefix
      ops.push(`setKeyPrefix:${nextPrefix}`)
    }),
    getItem: vi.fn(async (key: string) => {
      ops.push(`getItem:${key}`)
      return backingMap.get(`${prefix}${key}`) ?? null
    }),
    setItem: vi.fn(async (key: string, value: string) => {
      ops.push(`setItem:${key}`)
      if (
        options?.crashBeforePrimaryOverwriteOnKeyNext &&
        !crashedOnce &&
        key === 'refresh_token' &&
        backingMap.has(`${prefix}refresh_token`) &&
        backingMap.has(`${prefix}refresh_token_next`)
      ) {
        crashedOnce = true
        throw new Error('SIMULATED_POWER_LOSS_MID_ROTATION')
      }
      backingMap.set(`${prefix}${key}`, value)
    }),
    removeItem: vi.fn(async (key: string) => {
      ops.push(`removeItem:${key}`)
      backingMap.delete(`${prefix}${key}`)
    }),
  }

  return { plugin, backingMap, ops }
}

function LocationProbe() {
  const loc = useLocation()
  return <span data-testid="loc-probe">{loc.pathname}</span>
}

function AuthStateProbe({ storage }: { storage?: CapacitorAuthStorage }) {
  const { status, user, login, logout } = useAuth()
  return (
    <div>
      <span data-testid="auth-status">{status}</span>
      <span data-testid="auth-email">{user?.email ?? 'none'}</span>
      <span data-testid="storage-kind">
        {getAuthStorage() instanceof CapacitorAuthStorage ? 'native-keystore' : 'web-memory'}
      </span>
      <button
        type="button"
        onClick={() => void login({ email: 'aarav@cinepulse.local', password: 'User@12345' })}
      >
        MobileLogin
      </button>
      <button type="button" onClick={() => void logout()}>
        MobileLogout
      </button>
      {storage && <span data-testid="csrf-null">{String(storage.getCsrfToken())}</span>}
    </div>
  )
}

describe('Capacitor 8 Android Platform Layer & Mobile Auth (Prompt #22)', () => {
  beforeEach(() => {
    getAuthStorage().clear()
    configureApiClientHandlers({})
    resetApiClientFailureFlag()
    localStorage.clear()
    sessionStorage.clear()
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.useRealTimers()
  })

  it('CapacitorAuthStorage stores only refresh token in Keystore plugin (zero Web Storage) and recovers from mid-rotation crash', async () => {
    const { plugin, backingMap, ops } = createInMemorySecureStorageMock({
      crashBeforePrimaryOverwriteOnKeyNext: true,
    })
    const storage = new CapacitorAuthStorage({ secureStorage: plugin })

    // Initial login writes accessToken in memory + refreshToken in Keystore
    storage.setSession('access-1', 'ignored-csrf')
    expect(storage.getAccessToken()).toBe('access-1')
    expect(storage.getCsrfToken()).toBeNull()

    await storage.rotateRefreshToken('refresh-tok-1')
    expect(backingMap.get('cinepulse_auth_refresh_token')).toBe('refresh-tok-1')
    expect(backingMap.has('cinepulse_auth_refresh_token_next')).toBe(false)
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)

    // Simulate rotation crash AFTER writing refresh_token_next ('refresh-tok-2'), BEFORE overwriting primary
    await expect(storage.rotateRefreshToken('refresh-tok-2')).rejects.toThrow(
      'SIMULATED_POWER_LOSS_MID_ROTATION',
    )
    // Verify write order wrote refresh_token_next BEFORE touching refresh_token
    const lastNextIdx = ops.lastIndexOf('setItem:refresh_token_next')
    const lastPrimaryIdx = ops.lastIndexOf('setItem:refresh_token')
    expect(lastNextIdx).toBeGreaterThan(-1)
    expect(lastPrimaryIdx).toBeGreaterThan(lastNextIdx)

    // Next app launch reads via a fresh CapacitorAuthStorage instance -> promotes 'refresh-tok-2' safely
    const freshStorageOnRestart = new CapacitorAuthStorage({ secureStorage: plugin })
    const recovered = await freshStorageOnRestart.getRefreshToken()
    expect(recovered).toBe('refresh-tok-2')
    expect(backingMap.get('cinepulse_auth_refresh_token')).toBe('refresh-tok-2')
    expect(backingMap.has('cinepulse_auth_refresh_token_next')).toBe(false)

    await freshStorageOnRestart.clearAll()
    expect(freshStorageOnRestart.getAccessToken()).toBeNull()
    expect(backingMap.size).toBe(0)
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it('MobileAuthClient calls /mobile/auth/{login,refresh,logout}, clears Keystore on 401 replay, and wipes local Keystore even if logout network fails', async () => {
    const { plugin, backingMap } = createInMemorySecureStorageMock()
    const storage = new CapacitorAuthStorage({ secureStorage: plugin })
    const calls: string[] = []

    server.use(
      http.post('*/api/v1/mobile/auth/login', async ({ request }) => {
        calls.push('login')
        const body = (await request.json()) as { email: string; password: string }
        expect(body).toEqual({ email: 'aarav@cinepulse.local', password: 'User@12345' })
        return HttpResponse.json({
          accessToken: 'mob-access-1',
          refreshToken: 'mob-refresh-1',
          tokenType: 'Bearer',
          expiresInSec: 900,
          user: {
            userId: 2,
            name: 'Aarav',
            email: 'aarav@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        })
      }),
      http.post('*/api/v1/mobile/auth/refresh', async ({ request }) => {
        calls.push('refresh')
        const body = (await request.json()) as { refreshToken: string }
        if (body.refreshToken === 'mob-refresh-1') {
          return HttpResponse.json({
            accessToken: 'mob-access-2',
            refreshToken: 'mob-refresh-2',
            tokenType: 'Bearer',
            expiresInSec: 900,
            user: {
              userId: 2,
              name: 'Aarav',
              email: 'aarav@cinepulse.local',
              role: 'USER',
              ticketMode: 'M_TICKET',
            },
          })
        }
        return HttpResponse.json(
          { status: 401, code: 'REFRESH_TOKEN_REUSE_DETECTED', title: 'Unauthorized', detail: 'Replay detected' },
          { status: 401 },
        )
      }),
      http.post('*/api/v1/mobile/auth/logout', () => {
        calls.push('logout-network-error')
        return HttpResponse.error()
      }),
    )

    const loginRes = await loginMobile(
      { email: 'aarav@cinepulse.local', password: 'User@12345' },
      storage,
    )
    expect(loginRes.accessToken).toBe('mob-access-1')
    expect(storage.getAccessToken()).toBe('mob-access-1')
    expect(backingMap.get('cinepulse_auth_refresh_token')).toBe('mob-refresh-1')

    const refRes = await refreshMobileSession(storage)
    expect(refRes.accessToken).toBe('mob-access-2')
    expect(backingMap.get('cinepulse_auth_refresh_token')).toBe('mob-refresh-2')

    // Offline / network failure on logout MUST still wipe Keystore & memory
    await logoutMobile(storage)
    expect(storage.getAccessToken()).toBeNull()
    expect(backingMap.size).toBe(0)

    // Replay / 401 on refresh wipes Keystore cleanly
    await storage.rotateRefreshToken('stole-replayed-token')
    storage.setSession('stale-access')
    await expect(refreshMobileSession(storage)).rejects.toMatchObject({ status: 401 })
    expect(storage.getAccessToken()).toBeNull()
    expect(backingMap.size).toBe(0)
    expect(calls).toEqual(['login', 'refresh', 'logout-network-error', 'refresh'])
  })

  it('performs single-flight /mobile/auth/refresh once across 10 concurrent 401s on native and redirects to /login on replay 401', async () => {
    const { plugin, backingMap } = createInMemorySecureStorageMock()
    const storage = new CapacitorAuthStorage({ secureStorage: plugin })
    await storage.rotateRefreshToken('native-ref-1')
    storage.setSession('expired-native-jwt')
    setAuthStorage(storage)

    let mobileRefreshCalls = 0
    let webRefreshCalls = 0
    const onAuthFailure = vi.fn()
    configureApiClientHandlers({ onAuthFailure })

    server.use(
      http.post('*/api/v1/users/refresh', () => {
        webRefreshCalls += 1
        return HttpResponse.json({ status: 500 }, { status: 500 })
      }),
      http.post('*/api/v1/mobile/auth/refresh', async ({ request }) => {
        mobileRefreshCalls += 1
        await new Promise((resolve) => setTimeout(resolve, 25))
        const body = (await request.json()) as { refreshToken: string }
        if (body.refreshToken === 'native-ref-1') {
          return HttpResponse.json({
            accessToken: 'native-fresh-jwt',
            refreshToken: 'native-ref-2',
            tokenType: 'Bearer',
            expiresInSec: 900,
            user: {
              userId: 2,
              name: 'Aarav',
              email: 'aarav@cinepulse.local',
              role: 'USER',
              ticketMode: 'M_TICKET',
            },
          })
        }
        return HttpResponse.json(
          { status: 401, code: 'UNAUTHORIZED', title: 'Unauthorized', detail: 'Replay revoked' },
          { status: 401 },
        )
      }),
      http.get('*/api/v1/bookings/user/me', ({ request }) => {
        if (request.headers.get('authorization') !== 'Bearer native-fresh-jwt') {
          return HttpResponse.json(
            { status: 401, code: 'UNAUTHORIZED', title: 'Unauthorized', detail: 'Expired' },
            { status: 401 },
          )
        }
        return HttpResponse.json({
          content: [],
          page: 0,
          size: 10,
          totalElements: 0,
          totalPages: 0,
          last: true,
        })
      }),
    )

    const results = await Promise.all(Array.from({ length: 10 }, () => getMyBookings()))
    expect(results).toHaveLength(10)
    expect(mobileRefreshCalls).toBe(1)
    expect(webRefreshCalls).toBe(0)
    expect(backingMap.get('cinepulse_auth_refresh_token')).toBe('native-ref-2')

    // Now force 401 where rotated token is also rejected -> clears Keystore and routes via onAuthFailure
    storage.setSession('expired-again')
    server.use(
      http.get('*/api/v1/bookings/user/me', () =>
        HttpResponse.json({ status: 401, code: 'UNAUTHORIZED', detail: 'Expired' }, { status: 401 }),
      ),
    )
    await expect(apiClient.get('/bookings/user/me')).rejects.toMatchObject({ status: 401 })
    expect(backingMap.size).toBe(0)
    expect(onAuthFailure).toHaveBeenCalledTimes(1)
  })

  it('AuthProvider chooses CapacitorAuthStorage on native and keeps WebAuthStorage on web', async () => {
    vi.spyOn(platformModule, 'isNative').mockReturnValue(true)
    const { plugin } = createInMemorySecureStorageMock()
    const nativeStorage = new CapacitorAuthStorage({ secureStorage: plugin })
    await nativeStorage.rotateRefreshToken('boot-ref-1')

    server.use(
      http.post('*/api/v1/mobile/auth/refresh', () =>
        HttpResponse.json({
          accessToken: 'boot-jwt',
          refreshToken: 'boot-ref-2',
          tokenType: 'Bearer',
          expiresInSec: 900,
          user: {
            userId: 2,
            name: 'Aarav',
            email: 'aarav@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        }),
      ),
    )

    const { unmount } = render(
      <MemoryRouter initialEntries={['/']}>
        <ToastProvider>
          <AuthProvider storage={nativeStorage}>
            <AuthStateProbe storage={nativeStorage} />
          </AuthProvider>
        </ToastProvider>
      </MemoryRouter>,
    )

    expect(await screen.findByText('authenticated')).toBeInTheDocument()
    expect(screen.getByTestId('auth-email')).toHaveTextContent('aarav@cinepulse.local')
    expect(screen.getByTestId('storage-kind')).toHaveTextContent('native-keystore')
    expect(screen.getByTestId('csrf-null')).toHaveTextContent('null')
    unmount()

    // Web remains unchanged
    vi.spyOn(platformModule, 'isNative').mockReturnValue(false)
    const webStorage = new WebAuthStorage()
    setAuthStorage(webStorage)
    render(
      <MemoryRouter initialEntries={['/']}>
        <ToastProvider>
          <AuthProvider storage={webStorage} skipBootRefresh>
            <AuthStateProbe />
          </AuthProvider>
        </ToastProvider>
      </MemoryRouter>,
    )
    expect(screen.getByTestId('storage-kind')).toHaveTextContent('web-memory')
  })

  it('CapacitorBackHandler closes modal first, pops router history second, requires 2s double-back to exit at root, and cleans up listeners with zero duplicates', async () => {
    vi.useFakeTimers()

    let nextListenerId = 1
    const registeredListeners = new Map<number, (ev: { canGoBack: boolean }) => void>()
    const getActiveCallback = () => {
      const callbacks = Array.from(registeredListeners.values())
      return callbacks[callbacks.length - 1] ?? null
    }
    const removeFn = vi.fn(async () => undefined)
    const exitAppFn = vi.fn(async () => undefined)

    const appPluginMock: CapacitorAppPluginLike = {
      addListener: vi.fn(async (_ev, cb) => {
        const id = nextListenerId++
        registeredListeners.set(id, cb)
        return {
          remove: async () => {
            registeredListeners.delete(id)
            await removeFn()
          },
        }
      }),
      exitApp: exitAppFn,
    }

    let isModalOpen = true
    const closeModal = vi.fn(() => {
      isModalOpen = false
    })

    const { rerender, unmount } = render(
      <StrictMode>
        <MemoryRouter initialEntries={['/', '/movies']} initialIndex={1}>
          <ToastProvider>
            <CityProvider>
              <CapacitorBackHandler nativeOverride appPlugin={appPluginMock} />
              <LocationProbe />
              <Modal open={isModalOpen} onClose={closeModal} title="Top Modal">
                <p>Inside modal</p>
              </Modal>
            </CityProvider>
          </ToastProvider>
        </MemoryRouter>
      </StrictMode>,
    )

    await act(async () => {
      await Promise.resolve()
      await Promise.resolve()
    })

    expect(registeredListeners.size).toBe(1)
    expect(screen.getByTestId('loc-probe')).toHaveTextContent('/movies')

    // 1. First back press closes topmost modal WITHOUT popping router history
    await act(async () => {
      getActiveCallback()?.({ canGoBack: true })
    })
    expect(closeModal).toHaveBeenCalledTimes(1)
    rerender(
      <StrictMode>
        <MemoryRouter initialEntries={['/', '/movies']} initialIndex={1}>
          <ToastProvider>
            <CityProvider>
              <CapacitorBackHandler nativeOverride appPlugin={appPluginMock} />
              <LocationProbe />
              <Modal open={false} onClose={closeModal} title="Top Modal">
                <p>Inside modal</p>
              </Modal>
            </CityProvider>
          </ToastProvider>
        </MemoryRouter>
      </StrictMode>,
    )
    expect(screen.getByTestId('loc-probe')).toHaveTextContent('/movies')

    // 2. Second back press (no open modal, on /movies) pops React Router history back to /
    await act(async () => {
      getActiveCallback()?.({ canGoBack: true })
    })
    expect(screen.getByTestId('loc-probe')).toHaveTextContent('/')
    expect(exitAppFn).not.toHaveBeenCalled()

    // 3. First back press at root / shows toast without exiting
    await act(async () => {
      getActiveCallback()?.({ canGoBack: false })
    })
    expect(screen.getByText('Press back again to exit')).toBeInTheDocument()
    expect(exitAppFn).not.toHaveBeenCalled()

    // Wait > 2000ms -> window expires, pressing back shows toast again rather than exiting
    act(() => {
      vi.advanceTimersByTime(2200)
    })
    await act(async () => {
      getActiveCallback()?.({ canGoBack: false })
    })
    expect(exitAppFn).not.toHaveBeenCalled()

    // 4. Second press within 2000ms calls App.exitApp()
    act(() => {
      vi.advanceTimersByTime(500)
    })
    await act(async () => {
      getActiveCallback()?.({ canGoBack: false })
    })
    expect(exitAppFn).toHaveBeenCalledTimes(1)

    unmount()
    await act(async () => {
      await Promise.resolve()
    })
    expect(removeFn).toHaveBeenCalled()
    expect(registeredListeners.size).toBe(0)
  })

  it('initializes StatusBar safely and checks Admin scanner camera permissions cleanly', async () => {
    const statusBarMock: StatusBarPluginLike = {
      setStyle: vi.fn(async () => undefined),
      setOverlaysWebView: vi.fn(async () => {
        throw new Error('Android 15+ ignored')
      }),
      setBackgroundColor: vi.fn(async () => undefined),
    }

    await initNativeStatusBar({ nativeOverride: false, statusBarPlugin: statusBarMock })
    expect(statusBarMock.setStyle).not.toHaveBeenCalled()

    await initNativeStatusBar({ nativeOverride: true, statusBarPlugin: statusBarMock })
    expect(statusBarMock.setStyle).toHaveBeenCalledWith({ style: 'DARK' })
    expect(statusBarMock.setOverlaysWebView).toHaveBeenCalledWith({ overlay: true })
    expect(statusBarMock.setBackgroundColor).toHaveBeenCalledWith({ color: '#333545' })

    // Camera permission helper
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: { getUserMedia: vi.fn() },
    })
    Object.defineProperty(navigator, 'permissions', {
      configurable: true,
      value: { query: vi.fn().mockResolvedValue({ state: 'granted' }) },
    })
    expect(await prepareScannerCameraAccess(true)).toEqual({ allowed: true, state: 'granted' })

    Object.defineProperty(navigator, 'permissions', {
      configurable: true,
      value: { query: vi.fn().mockResolvedValue({ state: 'denied' }) },
    })
    const deniedRes = await prepareScannerCameraAccess(true)
    expect(deniedRes.allowed).toBe(false)
    expect(deniedRes.state).toBe('denied')
    expect(deniedRes.message).toMatch(/Android Settings/i)
  })

  it('does not trigger Capacitor Proxy .then() when resolving default SecureStorage dynamically', async () => {
    const backing = new Map<string, string>()
    let prefix = ''
    const proxyPlugin = new Proxy(
      {
        setKeyPrefix: async (p: string) => {
          prefix = p
        },
        getItem: async (k: string) => backing.get(`${prefix}${k}`) ?? null,
        setItem: async (k: string, v: string) => {
          backing.set(`${prefix}${k}`, v)
        },
        removeItem: async (k: string) => {
          backing.delete(`${prefix}${k}`)
        },
      },
      {
        get(target, prop, receiver) {
          if (prop === 'then') {
            throw new Error('"SecureStorage.then()" is not implemented on android')
          }
          return Reflect.get(target, prop, receiver)
        },
      },
    )

    vi.doMock('@aparajita/capacitor-secure-storage', () => ({
      SecureStorage: proxyPlugin,
    }))

    const { CapacitorAuthStorage: DynamicCapacitorAuthStorage } = await import(
      '../platform/CapacitorAuthStorage'
    )
    const storage = new DynamicCapacitorAuthStorage()
    await expect(storage.getRefreshToken()).resolves.toBeNull()
    await expect(storage.rotateRefreshToken('proxy-ref-1')).resolves.toBeUndefined()
    await expect(storage.getRefreshToken()).resolves.toBe('proxy-ref-1')
    vi.doUnmock('@aparajita/capacitor-secure-storage')
  })
})
