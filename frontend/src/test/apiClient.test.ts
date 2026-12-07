import axios from 'axios'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  apiClient,
  configureApiClientHandlers,
  createBookingHold,
  getAuthStorage,
  getMyBookings,
  logoutWeb,
  refreshWebSession,
  resetApiClientFailureFlag,
  setAuthStorage,
} from '../api'
import { fieldErrors, normalizeApiError, SERVER_UNREACHABLE_MESSAGE } from '../lib/errors'
import { WebAuthStorage } from '../lib/storage'
import { CapacitorAuthStorage } from '../platform'
import { server } from './mswServer'

describe('API client & error normalization', () => {
  beforeEach(() => {
    getAuthStorage().clear()
    configureApiClientHandlers({})
    resetApiClientFailureFlag()
  })

  it('single-flight refreshes once across 10 concurrent 401 responses and retries all callers', async () => {
    const storage = getAuthStorage()
    storage.setSession('expired-token', 'csrf-mem-1')

    let refreshCount = 0
    let capturedXsrf: string | null = null
    let bookingsCallCount = 0

    server.use(
      http.post('*/api/v1/users/refresh', ({ request }) => {
        refreshCount += 1
        capturedXsrf = request.headers.get('x-xsrf-token')
        return HttpResponse.json({
          accessToken: 'fresh-access-token',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'csrf-mem-2',
          user: {
            userId: 11,
            name: 'Aarav',
            email: 'aarav@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        })
      }),
      http.get('*/api/v1/bookings/user/me', ({ request }) => {
        bookingsCallCount += 1
        if (request.headers.get('authorization') !== 'Bearer fresh-access-token') {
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

    const results = await Promise.all(
      Array.from({ length: 10 }, () => getMyBookings({ tab: 'UPCOMING' })),
    )

    expect(results).toHaveLength(10)
    expect(refreshCount).toBe(1)
    expect(capturedXsrf).toBe('csrf-mem-1')
    expect(bookingsCallCount).toBe(20)
    expect(storage.getAccessToken()).toBe('fresh-access-token')
    expect(storage.getCsrfToken()).toBe('csrf-mem-2')
  })

  it('clears auth and triggers onAuthFailure exactly once when refresh fails across 10 concurrent 401s', async () => {
    const storage = new WebAuthStorage()
    storage.setSession('stale-token', 'csrf-123')
    const onAuthFailure = vi.fn()
    configureApiClientHandlers({ onAuthFailure })

    // Re-register on shared active storage
    getAuthStorage().setSession('stale-token', 'csrf-123')

    let refreshAttempts = 0
    server.use(
      http.post('*/api/v1/users/refresh', () => {
        refreshAttempts += 1
        return HttpResponse.json(
          { status: 401, code: 'INVALID_REFRESH_TOKEN', title: 'Unauthorized', detail: 'Revoked' },
          { status: 401 },
        )
      }),
      http.get('*/api/v1/bookings/user/me', () =>
        HttpResponse.json(
          { status: 401, code: 'UNAUTHORIZED', title: 'Unauthorized', detail: 'Token expired' },
          { status: 401 },
        ),
      ),
    )

    const settled = await Promise.allSettled(
      Array.from({ length: 10 }, () => getMyBookings({ tab: 'UPCOMING' })),
    )

    expect(settled.every((r) => r.status === 'rejected')).toBe(true)
    expect(refreshAttempts).toBe(1)
    expect(getAuthStorage().getAccessToken()).toBeNull()
    expect(getAuthStorage().getCsrfToken()).toBeNull()
    expect(onAuthFailure).toHaveBeenCalledTimes(1)
  })

  it('prefers in-memory csrfToken and falls back to XSRF-TOKEN cookie on refresh and logout', async () => {
    const sentTokens: Array<string | null> = []
    server.use(
      http.post('*/api/v1/users/refresh', ({ request }) => {
        sentTokens.push(request.headers.get('x-xsrf-token'))
        return HttpResponse.json({
          accessToken: 'tok-from-cookie',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'csrf-from-json',
          user: {
            userId: 5,
            name: 'Diya',
            email: 'diya@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        })
      }),
      http.post('*/api/v1/users/logout', ({ request }) => {
        sentTokens.push(request.headers.get('x-xsrf-token'))
        return new HttpResponse(null, { status: 204 })
      }),
    )

    document.cookie = 'XSRF-TOKEN=cookie-fallback-token; path=/'
    await refreshWebSession({ skipErrorToast: true })
    await logoutWeb(false)

    expect(sentTokens).toEqual(['cookie-fallback-token', 'csrf-from-json'])
  })

  it('never attaches Idempotency-Key unless explicitly passed by caller', async () => {
    let listHasIdemHeader = false
    let holdIdemHeader: string | null = null

    server.use(
      http.get('*/api/v1/bookings/user/me', ({ request }) => {
        listHasIdemHeader = request.headers.has('idempotency-key')
        return HttpResponse.json({
          content: [],
          page: 0,
          size: 10,
          totalElements: 0,
          totalPages: 0,
          last: true,
        })
      }),
      http.post('*/api/v1/bookings/hold', ({ request }) => {
        holdIdemHeader = request.headers.get('idempotency-key')
        return HttpResponse.json(
          {
            bookingId: 101,
            bookingReference: 'CP-20261207-ABC123',
            showId: 9,
            status: 'HOLD',
            createdAt: '2026-12-07T00:00:00Z',
            holdExpiresAt: '2026-12-07T00:10:00Z',
            serverTime: '2026-12-07T00:00:01Z',
            ticketSubtotal: 250,
            convenienceFee: 25,
            totalPrice: 275,
            seats: [],
          },
          { status: 201 },
        )
      }),
    )

    await getMyBookings()
    await createBookingHold({ showId: 9, seatIds: [1, 2] }, '11111111-1111-4111-8111-111111111111')

    expect(listHasIdemHeader).toBe(false)
    expect(holdIdemHeader).toBe('11111111-1111-4111-8111-111111111111')
  })

  it('normalizes RFC 9457 ProblemDetail and network errors into ApiError with fieldErrors helper', async () => {
    server.use(
      http.get('*/api/v1/movies/999', () =>
        HttpResponse.json(
          {
            status: 400,
            code: 'VALIDATION_ERROR',
            title: 'Bad Request',
            detail: 'Request validation failed',
            requestId: 'req-9457-xyz',
            errors: [
              { field: 'email', message: 'Invalid email format' },
              { field: 'password', message: 'Password is too weak' },
            ],
          },
          { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
        ),
      ),
      http.get('*/api/v1/offers', () => HttpResponse.error()),
    )

    let caughtProblem: unknown
    try {
      await apiClient.get('/movies/999')
    } catch (err) {
      caughtProblem = err
    }
    const normalized = normalizeApiError(caughtProblem)
    expect(normalized).toEqual({
      status: 400,
      code: 'VALIDATION_ERROR',
      title: 'Bad Request',
      detail: 'Request validation failed',
      requestId: 'req-9457-xyz',
      errors: [
        { field: 'email', message: 'Invalid email format' },
        { field: 'password', message: 'Password is too weak' },
      ],
      isNetworkError: false,
    })
    expect(fieldErrors(normalized)).toEqual({
      email: 'Invalid email format',
      password: 'Password is too weak',
    })

    let caughtNetwork: unknown
    try {
      await apiClient.get('/offers')
    } catch (err) {
      caughtNetwork = err
    }
    const networkErr = normalizeApiError(caughtNetwork)
    expect(networkErr.status).toBe(0)
    expect(networkErr.code).toBe('NETWORK_ERROR')
    expect(networkErr.detail).toBe(SERVER_UNREACHABLE_MESSAGE)
    expect(networkErr.isNetworkError).toBe(true)
    expect(axios.isAxiosError(caughtNetwork)).toBe(false)
  })

  it('shows server unreachable message on proxy 502/503/504 and ECONNREFUSED, while preserving generic message for real 500s', async () => {
    server.use(
      http.get('*/api/v1/proxy-502', () => new HttpResponse(null, { status: 502 })),
      http.get('*/api/v1/proxy-503', () => new HttpResponse('Bad Gateway', { status: 503 })),
      http.get('*/api/v1/proxy-504', () => new HttpResponse('', { status: 504 })),
      http.get('*/api/v1/real-500', () => new HttpResponse(null, { status: 500 })),
      http.get('*/api/v1/real-503-problem', () =>
        HttpResponse.json(
          {
            status: 503,
            code: 'POOL_SHEDDING',
            title: 'Service Unavailable',
            detail: 'Seat hold traffic is temporarily high.',
          },
          { status: 503 },
        ),
      ),
    )

    for (const path of ['/proxy-502', '/proxy-503', '/proxy-504']) {
      let caught: unknown
      try {
        await apiClient.get(path)
      } catch (err) {
        caught = err
      }
      const apiErr = normalizeApiError(caught)
      expect(apiErr.detail).toBe(SERVER_UNREACHABLE_MESSAGE)
      expect(apiErr.isNetworkError).toBe(true)
    }

    const econnRefusedErr = normalizeApiError(
      new axios.AxiosError('connect ECONNREFUSED 127.0.0.1:8080', 'ECONNREFUSED'),
    )
    expect(econnRefusedErr.detail).toBe(SERVER_UNREACHABLE_MESSAGE)
    expect(econnRefusedErr.isNetworkError).toBe(true)

    let caught500: unknown
    try {
      await apiClient.get('/real-500')
    } catch (err) {
      caught500 = err
    }
    const real500 = normalizeApiError(caught500)
    expect(real500.status).toBe(500)
    expect(real500.detail).toBe('An unexpected error occurred while processing your request.')
    expect(real500.isNetworkError).toBe(false)

    let caughtProblem503: unknown
    try {
      await apiClient.get('/real-503-problem')
    } catch (err) {
      caughtProblem503 = err
    }
    const realProblem503 = normalizeApiError(caughtProblem503)
    expect(realProblem503.status).toBe(503)
    expect(realProblem503.detail).toBe('Seat hold traffic is temporarily high.')
    expect(realProblem503.isNetworkError).toBe(false)
  })

  it('disables withCredentials when using CapacitorAuthStorage so cross-origin non-cookie API calls succeed', async () => {
    server.use(http.get('*/api/v1/cities', () => HttpResponse.json([])))

    const webRes = await apiClient.get('/cities')
    expect(webRes.config.withCredentials).toBe(true)

    const nativeStorage = new CapacitorAuthStorage()
    setAuthStorage(nativeStorage)
    try {
      const nativeRes = await apiClient.get('/cities')
      expect(nativeRes.config.withCredentials).toBe(false)
    } finally {
      setAuthStorage(new WebAuthStorage())
    }
  })
})
