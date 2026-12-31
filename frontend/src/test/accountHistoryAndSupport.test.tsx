import axe from 'axe-core'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import {
  MOCK_BOOKING_CONFIRMED_DETAIL,
  MOCK_BOOKING_SUMMARIES,
  MOCK_NOTIFICATIONS,
  MOCK_USER_PROFILE,
} from './fixtures'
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

describe('Bookings History, Details, Cancel, Profile, Offers, Notifications & Help (4.19 - 4.24)', () => {
  it('renders BookingsHistory tabs, hasIssuedTicket rules, empty states, and axe', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    const seenTabs: string[] = []
    server.use(
      http.get('*/api/v1/bookings/user/me', ({ request }) => {
        const tab = new URL(request.url).searchParams.get('tab') ?? 'UPCOMING'
        seenTabs.push(tab)
        if (tab === 'PAST') {
          return HttpResponse.json({
            content: [],
            page: 0,
            size: 10,
            totalElements: 0,
            totalPages: 0,
            last: true,
          })
        }
        if (tab === 'CANCELLED_AND_FAILED') {
          return HttpResponse.json({
            content: [
              {
                ...MOCK_BOOKING_SUMMARIES[0],
                bookingId: 9,
                bookingReference: 'CP-CANC-9',
                status: 'CANCELLED',
                hasIssuedTicket: true,
                ticketStatus: 'VOIDED',
                refundStatus: 'PROCESSED',
              },
              {
                ...MOCK_BOOKING_SUMMARIES[0],
                bookingId: 10,
                bookingReference: 'CP-FAIL-10',
                status: 'FAILED',
                hasIssuedTicket: false,
                ticketStatus: null,
                refundStatus: null,
              },
            ],
            page: 0,
            size: 10,
            totalElements: 2,
            totalPages: 1,
            last: true,
          })
        }
        return HttpResponse.json({
          content: MOCK_BOOKING_SUMMARIES,
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          last: true,
        })
      }),
    )

    const view = renderAuthRoute('/bookings')
    expect(await screen.findByText('CP-20261207-CONF04', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View M-Ticket / Pass' })).toBeInTheDocument()

    // Past empty state
    fireEvent.click(screen.getByRole('tab', { name: 'Past' }))
    expect(await screen.findByText('No past bookings yet')).toBeInTheDocument()

    // Cancelled & Failed shows View Voided Pass on CANCELLED-with-ticket and hides it on FAILED
    fireEvent.click(screen.getByRole('tab', { name: 'Cancelled & Failed' }))
    expect(await screen.findByText('CP-CANC-9')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View Voided Pass' })).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: /Pass/i })).toHaveLength(1)
    expect(seenTabs).toEqual(['UPCOMING', 'PAST', 'CANCELLED_AND_FAILED'])

    await act(async () => {
      const results = await axe.run(view.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    view.unmount()
  })

  it('renders BookingDetail refund ledger incl. zero-amount note, canCancel reasons, and self-service cancel variants', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // Zero-amount cancelled booking
    server.use(
      http.get('*/api/v1/bookings/5', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_CONFIRMED_DETAIL,
          bookingId: 5,
          status: 'CANCELLED',
          pricing: {
            ticketSubtotal: 90,
            convenienceFee: 9,
            discountAmount: 99,
            totalPrice: 0,
            couponCode: 'FLAT100',
          },
          refunds: [],
          canCancel: false,
          cancelDisabledReason: 'Booking is in CANCELLED status and cannot be cancelled',
        }),
      ),
    )
    const zeroView = renderAuthRoute('/bookings/5')
    expect(await zeroView.findByText('No refund required (zero-amount booking)')).toBeInTheDocument()
    expect(
      zeroView.getByText(/Cancellation unavailable: Booking is in CANCELLED status/),
    ).toBeInTheDocument()
    expect(zeroView.getByRole('button', { name: 'Cancel Booking' })).toBeDisabled()
    zeroView.unmount()

    // Paid booking cancellation -> refund created
    let cancelled = false
    server.use(
      http.get('*/api/v1/bookings/4', () =>
        HttpResponse.json(
          cancelled
            ? {
                ...MOCK_BOOKING_CONFIRMED_DETAIL,
                status: 'CANCELLED',
                canCancel: false,
                refunds: [
                  {
                    refundId: 501,
                    refundRef: 'SIM-REF-501',
                    refundMode: 'MOCK',
                    refundStatus: 'PROCESSED',
                    amount: 770,
                    reason: 'Plan changed',
                    createdAt: '2026-12-07T11:00:00Z',
                    completedAt: '2026-12-07T11:00:01Z',
                  },
                ],
              }
            : MOCK_BOOKING_CONFIRMED_DETAIL,
        ),
      ),
      http.put('*/api/v1/bookings/4/cancel', () => {
        cancelled = true
        return HttpResponse.json({
          bookingId: 4,
          status: 'CANCELLED',
          cancelledAt: '2026-12-07T11:00:00Z',
          refundId: 501,
          refundRef: 'SIM-REF-501',
          refundMode: 'MOCK',
          refundStatus: 'PROCESSED',
          refundAmount: 770,
        })
      }),
    )

    setDesktopViewport(true)
    const detailView = renderAuthRoute('/bookings/4')
    fireEvent.click(await detailView.findByRole('button', { name: 'Cancel Booking' }))
    fireEvent.click(await detailView.findByRole('button', { name: 'Confirm Cancellation' }))
    expect(await detailView.findByText('SIM-REF-501')).toBeInTheDocument()
    detailView.unmount()
  })

  it('validates Profile WhatsApp E.164 opt-in, forbids role fields, and logs out after password change', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    const putBodies: Record<string, unknown>[] = []
    let logoutCalled = false

    server.use(
      http.get('*/api/v1/users/me', () =>
        HttpResponse.json({
          ...MOCK_USER_PROFILE,
          whatsappNumber: '+91******3210',
        }),
      ),
      http.put('*/api/v1/users/me', async ({ request }) => {
        const body = (await request.json()) as Record<string, unknown>
        putBodies.push(body)
        return HttpResponse.json({
          ...MOCK_USER_PROFILE,
          whatsappNumber: '+91******3210',
          whatsappOptIn: Boolean(body.whatsappOptIn),
        })
      }),
      http.put('*/api/v1/users/me/password', () => new HttpResponse(null, { status: 204 })),
      http.post('*/api/v1/users/logout', () => {
        logoutCalled = true
        return new HttpResponse(null, { status: 204 })
      }),
    )

    const view = renderAuthRoute('/profile')
    expect(await screen.findByText('Saved: +91******3210')).toBeInTheDocument()

    // Invalid E.164 WhatsApp number blocked client-side
    fireEvent.change(screen.getByLabelText(/WhatsApp Number/i), {
      target: { value: '12345' },
    })
    fireEvent.click(
      screen.getByLabelText(/Receive WhatsApp booking confirmations/i),
    )
    fireEvent.click(screen.getByRole('button', { name: /Save Profile/i }))
    expect(await screen.findByText(/Enter a valid WhatsApp number with country code/)).toBeInTheDocument()

    // Valid E.164 saves without forbidden fields
    fireEvent.change(screen.getByLabelText(/WhatsApp Number/i), {
      target: { value: '+919876543210' },
    })
    fireEvent.click(screen.getByRole('button', { name: /Save Profile/i }))
    await waitFor(() => expect(putBodies).toHaveLength(1))
    expect(putBodies[0]).not.toHaveProperty('role')
    expect(putBodies[0]).not.toHaveProperty('email')
    expect(putBodies[0]).not.toHaveProperty('isActive')
    expect(putBodies[0]).not.toHaveProperty('authzVersion')

    await act(async () => {
      const results = await axe.run(view.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })

    // Password change calls logout & redirects to /login
    fireEvent.change(screen.getByLabelText(/^Current Password/i), {
      target: { value: 'OldPass@123' },
    })
    fireEvent.change(screen.getByLabelText(/^New Password/i), {
      target: { value: 'NewPass@456' },
    })
    fireEvent.change(screen.getByLabelText(/^Confirm Password/i), {
      target: { value: 'NewPass@456' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Update Password' }))

    await waitFor(() => expect(logoutCalled).toBe(true))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/login')
    })
    view.unmount()
  })

  it('renders Offers copy action, synced Notifications badge/read flow, Help FAQ accordion, and axe', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.assign(navigator, { clipboard: { writeText } })

    const offersView = renderAuthRoute('/offers')
    expect(await offersView.findByText('WELCOME20')).toBeInTheDocument()
    fireEvent.click(offersView.getAllByRole('button', { name: 'Copy Code' })[0])
    expect(writeText).toHaveBeenCalledWith('WELCOME20')
    expect(await offersView.findByText('Code WELCOME20 copied')).toBeInTheDocument()
    offersView.unmount()

    // NotificationsPage + CustomerLayout bell badge share synced unread state
    setDesktopViewport(true)
    server.use(
      http.get('*/api/v1/notifications/me', () =>
        HttpResponse.json({
          content: MOCK_NOTIFICATIONS,
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
          last: true,
        }),
      ),
    )
    const notifView = renderAuthRoute('/notifications')
    expect(await notifView.findByText('1 unread')).toBeInTheDocument()
    expect(
      notifView.getByRole('link', { name: 'Notifications (1 unread)' }),
    ).toBeInTheDocument()
    expect(
      notifView.getByText('Demonstration Preview — No External Message Sent'),
    ).toBeInTheDocument()

    fireEvent.click(notifView.getByRole('button', { name: 'Mark as Read' }))
    expect(await notifView.findByText('0 unread')).toBeInTheDocument()
    expect(notifView.getByRole('link', { name: 'Notifications' })).toBeInTheDocument()
    notifView.unmount()

    // Help FAQ accordion toggle + axe
    const helpView = renderAuthRoute('/help')
    expect(await helpView.findByRole('heading', { name: 'Help & Support' })).toBeInTheDocument()
    const waBtn = helpView.getByRole('button', { name: /How do WhatsApp confirmations work/i })
    expect(waBtn).toHaveAttribute('aria-expanded', 'false')
    fireEvent.click(waBtn)
    expect(waBtn).toHaveAttribute('aria-expanded', 'true')
    await act(async () => {
      const results = await axe.run(helpView.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    helpView.unmount()
  })
})
