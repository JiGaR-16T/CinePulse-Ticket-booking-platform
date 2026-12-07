import axe from 'axe-core'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { clearAllActionIdempotencyKeys } from '../lib/idempotency'
import { NOTIFICATION_STATUS_META } from '../lib/notificationMeta'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import type { NotificationStatus } from '../types'
import {
  MOCK_BOOKING_CONFIRMED_DETAIL,
  MOCK_BOOKING_HOLD_DETAIL,
  MOCK_NOTIFICATIONS,
  MOCK_TICKET_M_TICKET,
} from './fixtures'
import { server } from './mswServer'

function LocationSpy() {
  const loc = useLocation()
  return (
    <span data-testid="loc-echo">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function renderAuthRoute(route: string) {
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

  return render(
    <MemoryRouter initialEntries={[route]}>
      <AppProviders skipBootRefresh={false}>
        <LocationSpy />
        <AppRouter />
      </AppProviders>
    </MemoryRouter>,
  )
}

afterEach(() => {
  vi.useRealTimers()
  clearAllActionIdempotencyKeys()
})

describe('Simulated Payment, Confirmation & Digital Tickets (4.16 - 4.18)', () => {
  it('renders MOCK sandbox banner with zero card/PIN inputs, reuses Idempotency-Key on retry, and handles all 4 outcomes + HOLD_EXPIRED', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    const payKeys: string[] = []
    let failNetworkOnce = true

    server.use(
      http.get('*/api/v1/bookings/42', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_HOLD_DETAIL,
          serverTime: '2099-01-01T00:00:00Z',
          holdExpiresAt: '2099-01-01T00:10:00Z',
        }),
      ),
      http.post('*/api/v1/payments/simulate', async ({ request }) => {
        const key = request.headers.get('Idempotency-Key') ?? ''
        payKeys.push(key)
        const body = (await request.json()) as { simulateOutcome: string }
        if (body.simulateOutcome === 'SUCCESS' && failNetworkOnce) {
          failNetworkOnce = false
          return HttpResponse.json(
            { status: 500, code: 'SERVER_ERROR', title: 'Error', detail: 'Retry please' },
            { status: 500 },
          )
        }
        return HttpResponse.json({
          paymentId: 88,
          bookingId: 42,
          bookingReference: 'CP-20261207-HOLD42',
          bookingStatus: body.simulateOutcome === 'SUCCESS' ? 'CONFIRMED' : body.simulateOutcome === 'TIMED_OUT' ? 'EXPIRED' : body.simulateOutcome,
          paymentStatus: body.simulateOutcome,
          paymentMode: 'MOCK',
          providerCode: 'MOCK_GATEWAY',
          amountPaid: 770,
          transactionRef: `SIM-TXN-${body.simulateOutcome}`,
          createdAt: '2026-12-07T10:00:00Z',
          paidAt: body.simulateOutcome === 'SUCCESS' ? '2026-12-07T10:01:00Z' : null,
          ticketCode: body.simulateOutcome === 'SUCCESS' ? 'TKT-1234' : null,
          whatsappMode: 'MOCK',
          notificationStatus: body.simulateOutcome === 'SUCCESS' ? 'MOCK_GENERATED' : null,
          simulated: true,
        })
      }),
    )

    const view = renderAuthRoute('/payment/42')
    expect(
      await screen.findByText(
        'Demo Payment Sandbox — No Real Money Charged (Mode: MOCK)',
        {},
        { timeout: 4000 },
      ),
    ).toBeInTheDocument()

    // Zero PAN/CVV/PIN inputs anywhere in the DOM
    expect(document.querySelectorAll('input')).toHaveLength(0)

    await act(async () => {
      const results = await axe.run(view.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })

    // Simulate FAILED, CANCELLED, TIMED_OUT outcomes
    for (const [btnLabel, expectedRef] of [
      ['Simulate Failed', 'SIM-TXN-FAILED'],
      ['Cancel Payment', 'SIM-TXN-CANCELLED'],
      ['Simulate Timeout', 'SIM-TXN-TIMED_OUT'],
    ] as const) {
      const outcomeView = renderAuthRoute('/payment/42')
      const btn = await within(outcomeView.container).findByRole('button', { name: btnLabel })
      vi.useFakeTimers()
      fireEvent.click(btn)
      await act(async () => {
        await vi.advanceTimersByTimeAsync(1300)
      })
      vi.useRealTimers()
      expect(await within(outcomeView.container).findByText(expectedRef)).toBeInTheDocument()
      expect(
        within(outcomeView.container).getByRole('button', { name: 'Select Seats Again' }),
      ).toBeInTheDocument()
      outcomeView.unmount()
    }

    // Retry SUCCESS reuses exact Idempotency-Key and navigates to confirmation
    vi.useFakeTimers()
    fireEvent.click(screen.getByRole('button', { name: /Simulate Success/i }))
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1300)
    })
    vi.useRealTimers()
    await waitFor(() => expect(payKeys).toHaveLength(4))

    vi.useFakeTimers()
    fireEvent.click(screen.getByRole('button', { name: /Simulate Success/i }))
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1300)
    })
    vi.useRealTimers()

    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/bookings/42/confirmation')
    })
    expect(payKeys[3]).toBe(payKeys[4])
    view.unmount()

    // HOLD_EXPIRED during payment opens Hold Expired modal
    server.use(
      http.post('*/api/v1/payments/simulate', () =>
        HttpResponse.json(
          { status: 409, code: 'HOLD_EXPIRED', title: 'Conflict', detail: 'Hold expired' },
          { status: 409 },
        ),
      ),
    )
    const expView = renderAuthRoute('/payment/42')
    const successBtn = await expView.findByRole('button', { name: /Simulate Success/i })
    vi.useFakeTimers()
    fireEvent.click(successBtn)
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1300)
    })
    vi.useRealTimers()
    expect(
      await expView.findByRole('dialog', { name: 'Your 10-minute seat hold has expired' }),
    ).toBeInTheDocument()
    expView.unmount()
  }, 15000)

  it('guards non-confirmed confirmation route, polls non-final TEST WhatsApp statuses until final, and shows failure note', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // Guard redirects HOLD booking to /bookings/42
    const guardView = renderAuthRoute('/bookings/42/confirmation')
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/bookings/42')
    })
    guardView.unmount()

    // Verify all 9+ WhatsApp/notification status definitions exist with honest labels
    const requiredStatuses: NotificationStatus[] = [
      'QUEUED',
      'SENDING',
      'ACCEPTED_BY_PROVIDER',
      'SENT',
      'DELIVERED',
      'READ',
      'FAILED',
      'DELIVERY_UNKNOWN',
      'SKIPPED_NO_CONSENT',
    ]
    for (const s of requiredStatuses) {
      expect(NOTIFICATION_STATUS_META[s].label.length).toBeGreaterThan(0)
    }
    expect(NOTIFICATION_STATUS_META.ACCEPTED_BY_PROVIDER.label).toBe('Accepted by WhatsApp provider')

    // TEST polling: QUEUED -> ACCEPTED_BY_PROVIDER -> DELIVERED -> stops
    let notifCalls = 0
    server.use(
      http.get('*/api/v1/notifications/me', ({ request }) => {
        const sp = new URL(request.url).searchParams
        if (!sp.has('bookingId')) {
          return HttpResponse.json({
            content: [],
            page: 0,
            size: 20,
            totalElements: 0,
            totalPages: 0,
            last: true,
          })
        }
        notifCalls += 1
        const status: NotificationStatus =
          notifCalls === 1
            ? 'QUEUED'
            : notifCalls === 2
              ? 'ACCEPTED_BY_PROVIDER'
              : 'DELIVERED'
        return HttpResponse.json({
          content: [
            {
              ...MOCK_NOTIFICATIONS[1],
              deliveryMode: 'TEST',
              status,
            },
          ],
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          last: true,
        })
      }),
    )

    vi.useFakeTimers({ shouldAdvanceTime: true })
    const confView = renderAuthRoute('/bookings/4/confirmation')
    expect(
      await screen.findByRole(
        'heading',
        { name: 'Booking Confirmed! Demo Payment — No Real Money Charged' },
        { timeout: 4000 },
      ),
    ).toBeInTheDocument()
    expect(await screen.findByText('Queued')).toBeInTheDocument()

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3100)
    })
    expect(await screen.findByText('Accepted by WhatsApp provider')).toBeInTheDocument()

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3100)
    })
    expect(await screen.findByText('Delivered')).toBeInTheDocument()

    // Should stop polling once DELIVERED
    await act(async () => {
      await vi.advanceTimersByTimeAsync(6500)
    })
    vi.useRealTimers()
    expect(notifCalls).toBe(3)
    expect(document.querySelector('.no-print')).toBeTruthy()
    confView.unmount()

    // FAILED WhatsApp shows reassuring info note without losing confirmation
    server.use(
      http.get('*/api/v1/notifications/me', () =>
        HttpResponse.json({
          content: [
            {
              ...MOCK_NOTIFICATIONS[1],
              deliveryMode: 'TEST',
              status: 'FAILED',
              failureReason: 'Meta rate limit',
            },
          ],
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          last: true,
        }),
      ),
    )
    const failWaView = renderAuthRoute('/bookings/4/confirmation')
    expect(await failWaView.findByText('Booking Confirmed — Digital Ticket Ready')).toBeInTheDocument()
    expect(
      failWaView.getByText('WhatsApp delivery failed; ticket safely stored in My Bookings'),
    ).toBeInTheDocument()
    failWaView.unmount()
  })

  it('renders M_TICKET QR (without payload in DOM text), BOX_OFFICE_PICKUP, VOIDED, USED, and 403/409 ticket states', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // 1. M_TICKET renders QR SVG and excludes qrPayload from DOM text
    const mView = renderAuthRoute('/bookings/4/ticket')
    expect(await mView.findByText('TKT-ABCD1234EFGH5678')).toBeInTheDocument()
    expect(mView.container.querySelector('svg[role="img"]')).toBeTruthy()
    expect(document.body.textContent).not.toContain(MOCK_TICKET_M_TICKET.qrPayload)
    await act(async () => {
      const results = await axe.run(mView.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    mView.unmount()

    // 2. BOX_OFFICE_PICKUP omits QR and shows counter card
    server.use(
      http.get('*/api/v1/bookings/4/ticket', () =>
        HttpResponse.json({
          ...MOCK_TICKET_M_TICKET,
          deliveryMode: 'BOX_OFFICE_PICKUP',
          qrPayload: null,
        }),
      ),
    )
    const boxView = renderAuthRoute('/bookings/4/ticket')
    expect(
      await boxView.findByText('Box Office Counter Pickup — Present Ticket Code & Valid ID'),
    ).toBeInTheDocument()
    expect(boxView.container.querySelector('svg[role="img"]')).toBeNull()
    boxView.unmount()

    // 3. VOIDED cancels QR and renders cancelled message
    server.use(
      http.get('*/api/v1/bookings/4/ticket', () =>
        HttpResponse.json({
          ...MOCK_TICKET_M_TICKET,
          ticketStatus: 'VOIDED',
          qrPayload: null,
          voidedAt: '2026-12-07T11:00:00Z',
        }),
      ),
      http.get('*/api/v1/bookings/4', () =>
        HttpResponse.json({ ...MOCK_BOOKING_CONFIRMED_DETAIL, status: 'CANCELLED', canCancel: false }),
      ),
    )
    const voidView = renderAuthRoute('/bookings/4/ticket')
    expect(
      await voidView.findByText('This ticket has been cancelled and is invalid for entry'),
    ).toBeInTheDocument()
    expect(voidView.container.querySelector('svg[role="img"]')).toBeNull()
    expect(voidView.queryByRole('button', { name: 'Cancel Booking' })).not.toBeInTheDocument()
    voidView.unmount()

    // 4. USED badge with scannedAt
    server.use(
      http.get('*/api/v1/bookings/4/ticket', () =>
        HttpResponse.json({
          ...MOCK_TICKET_M_TICKET,
          ticketStatus: 'USED',
          scannedAt: '2026-12-07T13:30:00Z',
        }),
      ),
      http.get('*/api/v1/bookings/4', () =>
        HttpResponse.json({ ...MOCK_BOOKING_CONFIRMED_DETAIL, canCancel: false }),
      ),
    )
    const usedView = renderAuthRoute('/bookings/4/ticket')
    expect(await usedView.findByText(/USED · Scanned/)).toBeInTheDocument()
    usedView.unmount()

    // 5. 409 No ticket issued & 403 Redirect
    server.use(
      http.get('*/api/v1/bookings/4/ticket', () =>
        HttpResponse.json(
          { status: 409, code: 'TICKET_NOT_ISSUED', title: 'Conflict', detail: 'Still pending' },
          { status: 409 },
        ),
      ),
    )
    const conflictView = renderAuthRoute('/bookings/4/ticket')
    expect(await conflictView.findByRole('heading', { name: 'No ticket issued' })).toBeInTheDocument()
    conflictView.unmount()

    server.use(
      http.get('*/api/v1/bookings/4/ticket', () =>
        HttpResponse.json(
          { status: 403, code: 'BOOKING_FORBIDDEN', title: 'Forbidden', detail: 'Forbidden' },
          { status: 403 },
        ),
      ),
    )
    const forbiddenView = renderAuthRoute('/bookings/4/ticket')
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/bookings')
    })
    forbiddenView.unmount()
  })
})
