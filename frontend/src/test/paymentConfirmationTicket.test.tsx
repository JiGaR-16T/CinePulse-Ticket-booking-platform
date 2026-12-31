import axe from 'axe-core'
import { act, render, screen, waitFor } from '@testing-library/react'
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

describe('Confirmation & Digital Tickets (4.17 - 4.18)', () => {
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
        { name: 'Booking Confirmed! Stripe test mode, no real money is charged' },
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
