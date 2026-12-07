import axe from 'axe-core'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { saveGuestSeatSelection } from '../lib/guestSeatSelection'
import { clearAllActionIdempotencyKeys } from '../lib/idempotency'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import { MOCK_BOOKING_HOLD_DETAIL, MOCK_SEAT_LAYOUT } from './fixtures'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

function LocationSpy() {
  const loc = useLocation()
  return (
    <span data-testid="loc-echo">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function renderFlow(route: string, authenticated: boolean) {
  if (authenticated) {
    server.use(
      http.post('*/api/v1/users/refresh', () =>
        HttpResponse.json({
          accessToken: 'user-jwt',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'user-csrf',
          user: {
            userId: 5,
            name: 'Aarav',
            email: 'aarav@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        }),
      ),
    )
  }

  return render(
    <MemoryRouter initialEntries={[route]}>
      <AppProviders skipBootRefresh={!authenticated}>
        <LocationSpy />
        <AppRouter />
      </AppProviders>
    </MemoryRouter>,
  )
}

afterEach(() => {
  vi.useRealTimers()
  clearAllActionIdempotencyKeys()
  sessionStorage.clear()
})

describe('SeatQuantityModal, SeatLayout, Checkout & Coupons (4.12 - 4.15)', () => {
  it('handles SeatQuantityModal bounds, remaining-seats note, mobile sheet, and navigation', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })
    server.use(
      http.get('*/api/v1/shows/movie/101/grouped', () =>
        HttpResponse.json([
          {
            id: 10,
            name: 'CinePulse IMAX Lower Parel',
            area: 'Lower Parel',
            address: 'High Street Phoenix, Mumbai',
            timezone: 'Asia/Kolkata',
            allowsCancellation: true,
            shows: [
              {
                showId: 501,
                screenId: 20,
                screenName: 'Audi 1 IMAX',
                startAtUtc: '2026-12-07T13:45:00Z',
                startAtLocal: '2026-12-07T19:15:00+05:30',
                localDate: '2026-12-07',
                formatCode: 'IMAX',
                languageName: 'English',
                allowsCancellation: true,
                availableSeats: 3,
                totalSeats: 96,
                statusColor: 'AMBER',
                tierPriceSummary: [
                  { category: 'NORMAL', minimumPrice: 200, maximumPrice: 200 },
                  { category: 'PREMIUM', minimumPrice: 350, maximumPrice: 350 },
                ],
              },
            ],
          },
        ]),
      ),
    )

    setDesktopViewport(false)
    const view = renderFlow('/movies/101/showtimes', false)
    const pill = await screen.findByRole(
      'button',
      { name: /Echoes of Horizon at CinePulse IMAX Lower Parel.*Filling Fast/i },
      { timeout: 4000 },
    )
    fireEvent.click(pill)

    const dialog = await screen.findByRole('dialog', { name: 'How many seats?' })
    expect(within(dialog).getByText('Only 3 seats remaining for this show')).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: '4' })).toBeDisabled()
    expect(within(dialog).getByRole('button', { name: '3' })).toBeEnabled()

    fireEvent.click(within(dialog).getByRole('button', { name: '3' }))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Select Seats' }))

    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/shows/501/seats?count=3')
    })
    expect(await screen.findByText('All eyes this way please!')).toBeInTheDocument()
    view.unmount()
  })

  it('renders seat layout states, contiguous auto-select, 15s polling, idempotency retry, 409 conflict & sold-out', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    let layoutCalls = 0
    const holdKeys: string[] = []
    let failHoldFirstTime = true

    server.use(
      http.get('*/api/v1/shows/501/seat-layout', () => {
        layoutCalls += 1
        if (layoutCalls === 1) {
          return HttpResponse.json(MOCK_SEAT_LAYOUT)
        }
        // Second call (after 15s poll or 409 refresh): B2 is now HELD
        return HttpResponse.json({
          ...MOCK_SEAT_LAYOUT,
          availableSeats: 5,
          seats: MOCK_SEAT_LAYOUT.seats.map((s) =>
            s.seatId === 1002 ? { ...s, effectiveStatus: 'HOLD' } : s,
          ),
        })
      }),
      http.post('*/api/v1/bookings/hold', async ({ request }) => {
        const key = request.headers.get('Idempotency-Key') ?? ''
        holdKeys.push(key)
        if (failHoldFirstTime) {
          failHoldFirstTime = false
          return HttpResponse.json(
            { status: 500, code: 'INTERNAL_ERROR', title: 'Error', detail: 'Transient error' },
            { status: 500 },
          )
        }
        return HttpResponse.json({
          bookingId: 42,
          bookingReference: 'CP-20261207-HOLD42',
          showId: 501,
          status: 'HOLD',
          createdAt: '2026-12-07T10:00:00Z',
          holdExpiresAt: '2099-01-01T00:10:00Z',
          serverTime: '2099-01-01T00:00:00Z',
          ticketSubtotal: 400,
          convenienceFee: 40,
          totalPrice: 440,
          seats: [],
        })
      }),
    )

    vi.useFakeTimers({ shouldAdvanceTime: true })
    setDesktopViewport(true)
    const view = renderFlow('/shows/501/seats?count=2', true)

    expect(await screen.findByText('All eyes this way please!', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.getByText(/PREMIUM — ₹350\.00/)).toBeInTheDocument()
    expect(screen.getByText(/NORMAL — ₹200\.00/)).toBeInTheDocument()

    // Check 4 states with labels
    expect(screen.getByRole('button', { name: /Seat B1, PREMIUM, ₹350\.00, Available/ })).toBeEnabled()
    expect(screen.getByRole('button', { name: /Seat B5, PREMIUM, ₹350\.00, Held by another customer/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /Seat A4, NORMAL, ₹200\.00, Held by you/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /Seat B6, PREMIUM, ₹350\.00, Booked/ })).toBeDisabled()

    // Contiguous auto-select of count=2 when clicking B1 selects B1 and B2 (₹700.00)
    fireEvent.click(screen.getByRole('button', { name: /Seat B1, PREMIUM/ }))
    expect(screen.getByText('2 Seats: B1, B2')).toBeInTheDocument()
    expect(screen.getByText('Ticket Subtotal: ₹700.00')).toBeInTheDocument()

    // 15s background polling drops conflicted B2 cleanly with toast
    await act(async () => {
      await vi.advanceTimersByTimeAsync(15_100)
    })
    vi.useRealTimers()
    expect(await screen.findByText('1 Seat: B1')).toBeInTheDocument()

    // Toggle contiguous off and manually pick A1, A2 -> retry hold reuses same Idempotency-Key
    fireEvent.click(screen.getByRole('button', { name: /Seat B1, PREMIUM/ }))
    fireEvent.click(screen.getByLabelText(/Auto-select up to 2 contiguous seats/i))
    fireEvent.click(screen.getByRole('button', { name: /Seat A1, NORMAL/ }))
    fireEvent.click(screen.getByRole('button', { name: /Seat A2, NORMAL/ }))
    expect(screen.getByText('2 Seats: A1, A2')).toBeInTheDocument()
    expect(screen.getByText('Ticket Subtotal: ₹400.00')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Proceed to Pay' }))
    expect(await screen.findByRole('dialog', { name: 'Terms & Conditions' })).toBeInTheDocument()

    // First tap gets 500, second tap reuses identical Idempotency-Key and succeeds
    fireEvent.click(screen.getByRole('button', { name: 'Accept' }))
    await waitFor(() => expect(holdKeys).toHaveLength(1))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Accept' })).toBeEnabled())

    fireEvent.click(screen.getByRole('button', { name: 'Accept' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/checkout/42')
    })
    expect(holdKeys).toHaveLength(2)
    expect(holdKeys[0]).toBe(holdKeys[1])
    view.unmount()

    // 409 conflict refreshes seat map and clears selection
    server.use(
      http.get('*/api/v1/shows/501/seat-layout', () => HttpResponse.json(MOCK_SEAT_LAYOUT)),
      http.post('*/api/v1/bookings/hold', () =>
        HttpResponse.json(
          { status: 409, code: 'SEAT_UNAVAILABLE', title: 'Conflict', detail: 'Seat conflict' },
          { status: 409 },
        ),
      ),
    )
    const conflictView = renderFlow('/shows/501/seats?count=1', true)
    fireEvent.click(await screen.findByRole('button', { name: /Seat B1, PREMIUM/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Proceed to Pay' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Accept' }))
    expect(
      await screen.findByText('Selected seats were just reserved by another customer. Refreshing map...'),
    ).toBeInTheDocument()
    conflictView.unmount()
  })

  it('persists guest selection in sessionStorage and restores/re-validates after login, plus sold-out state and axe', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // Guest accepts Venue Terms -> saved in sessionStorage -> redirected to /login?next=...
    const guestView = renderFlow('/shows/501/seats?count=2', false)
    fireEvent.click(await screen.findByRole('button', { name: /Seat B1, PREMIUM/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Proceed to Pay' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Accept' }))

    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/login?next=%2Fshows%2F501%2Fseats%3Fcount%3D2')
    })
    expect(sessionStorage.getItem('cinepulse_guest_seat_selection')).toContain('1001')
    expect(localStorage.getItem('cinepulse_guest_seat_selection')).toBeNull()
    guestView.unmount()

    // Authenticated return re-validates saved seats (1001 valid, 1005 BOOKED dropped)
    saveGuestSeatSelection({ showId: 501, seatIds: [1001, 1005], targetCount: 2 })
    const restoredView = renderFlow('/shows/501/seats?count=2', true)
    expect(await screen.findByText('1 Seat: B1')).toBeInTheDocument()
    expect(sessionStorage.getItem('cinepulse_guest_seat_selection')).toBeNull()

    await act(async () => {
      const results = await axe.run(restoredView.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    restoredView.unmount()

    // Sold-out showtime banner
    server.use(
      http.get('*/api/v1/shows/502/seat-layout', () =>
        HttpResponse.json({
          ...MOCK_SEAT_LAYOUT,
          showId: 502,
          availableSeats: 0,
          statusColor: 'SOLD_OUT',
          seats: MOCK_SEAT_LAYOUT.seats.map((s) => ({ ...s, effectiveStatus: 'BOOKED' })),
        }),
      ),
    )
    const soldOutView = renderFlow('/shows/502/seats?count=2', true)
    expect(await screen.findByText(/Show is currently Sold Out/i)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Proceed to Pay' })).toBeDisabled()
    soldOutView.unmount()
  })

  it('handles Checkout countdown with serverTime drift, coupons, release seats, expiry modal, 403 redirect, and axe', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // Server says 125 seconds left even if local clock differs
    const nowIso = '2030-06-01T10:00:00Z'
    const expIso = '2030-06-01T10:02:05Z'
    server.use(
      http.get('*/api/v1/bookings/42', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_HOLD_DETAIL,
          serverTime: nowIso,
          holdExpiresAt: expIso,
        }),
      ),
      http.post('*/api/v1/coupons/validate', async ({ request }) => {
        const body = (await request.json()) as { code: string }
        if (body.code === 'EXPIRED') {
          return HttpResponse.json(
            { status: 400, code: 'COUPON_EXPIRED', title: 'Bad Request', detail: 'Coupon has expired' },
            { status: 400 },
          )
        }
        if (body.code === 'MIN999') {
          return HttpResponse.json(
            { status: 400, code: 'COUPON_MIN_ORDER_NOT_MET', title: 'Bad Request', detail: 'Minimum order ₹999 required' },
            { status: 400 },
          )
        }
        if (body.code === 'MAXED') {
          return HttpResponse.json(
            { status: 400, code: 'COUPON_LIMIT_REACHED', title: 'Bad Request', detail: 'Coupon usage limit reached' },
            { status: 400 },
          )
        }
        return HttpResponse.json({
          valid: true,
          code: 'WELCOME20',
          discountAmount: 150,
          finalTotal: 620,
          message: 'Coupon WELCOME20 applied',
        })
      }),
      http.put('*/api/v1/bookings/42/cancel-hold', () =>
        HttpResponse.json({ bookingId: 42, status: 'CANCELLED' }),
      ),
    )

    vi.useFakeTimers({ shouldAdvanceTime: true })
    setDesktopViewport(true)
    const view = renderFlow('/checkout/42', true)
    expect(await screen.findByText('Complete booking in 02:05', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.getByText('₹700.00')).toBeInTheDocument()
    expect(screen.getByText('₹70.00')).toBeInTheDocument()
    expect(screen.getAllByText('₹770.00').length).toBeGreaterThanOrEqual(1)

    // Error mappings on coupon validate
    const promoInput = screen.getByLabelText('Promo code')
    fireEvent.change(promoInput, { target: { value: 'EXPIRED' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }))
    expect(await screen.findByText('Coupon expired')).toBeInTheDocument()

    fireEvent.change(promoInput, { target: { value: 'MIN999' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }))
    expect(await screen.findByText('Minimum order ₹999 required')).toBeInTheDocument()

    fireEvent.change(promoInput, { target: { value: 'MAXED' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }))
    expect(await screen.findByText('Coupon usage limit reached')).toBeInTheDocument()

    // Valid coupon apply + remove
    fireEvent.change(promoInput, { target: { value: 'WELCOME20' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }))
    expect(await screen.findByText(/Applied: -₹150\.00 \(WELCOME20\)/)).toBeInTheDocument()
    expect(screen.getAllByText('₹620.00').length).toBeGreaterThanOrEqual(1)

    await act(async () => {
      const results = await axe.run(view.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })

    // Countdown tick to 00:00 -> opens Hold Expired modal and disables payment
    await act(async () => {
      await vi.advanceTimersByTimeAsync(126_000)
    })
    vi.useRealTimers()
    expect(
      await screen.findByRole('dialog', { name: 'Your 10-minute seat hold has expired' }),
    ).toBeInTheDocument()
    view.unmount()

    // Release seats flow navigates back to /shows/501/seats
    const releaseView = renderFlow('/checkout/42', true)
    await screen.findByText('Booking Summary')
    fireEvent.click(screen.getAllByRole('button', { name: /Release Seats/i })[0])
    fireEvent.click(await screen.findByRole('button', { name: 'Confirm Release' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/shows/501/seats')
    })
    releaseView.unmount()

    // 403 on another user's booking redirects safely to /bookings
    server.use(
      http.get('*/api/v1/bookings/999', () =>
        HttpResponse.json(
          { status: 403, code: 'BOOKING_FORBIDDEN', title: 'Forbidden', detail: 'Not owner' },
          { status: 403 },
        ),
      ),
    )
    const forbiddenView = renderFlow('/checkout/999', true)
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/bookings')
    })
    forbiddenView.unmount()
  })
})
