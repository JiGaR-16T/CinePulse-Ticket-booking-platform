import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { clearAllActionIdempotencyKeys } from '../lib/idempotency'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import { MOCK_BOOKING_CONFIRMED_DETAIL, MOCK_BOOKING_HOLD_DETAIL, MOCK_TICKET_M_TICKET } from './fixtures'
import { server } from './mswServer'

function LocationSpy() {
  const loc = useLocation()
  return <span data-testid="loc-echo">{loc.pathname}</span>
}

function renderAsUser(route: string, role: 'USER' | 'ADMIN' = 'USER') {
  server.use(
    http.post('*/api/v1/users/refresh', () =>
      HttpResponse.json({
        accessToken: 'jwt-token',
        tokenType: 'Bearer',
        expiresInSec: 900,
        csrfToken: 'csrf-token',
        user: {
          userId: role === 'ADMIN' ? 1 : 5,
          name: role === 'ADMIN' ? 'Admin' : 'Aarav',
          email: role === 'ADMIN' ? 'admin@cinepulse.local' : 'aarav@cinepulse.local',
          role,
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
  clearAllActionIdempotencyKeys()
  delete window.Youpi
  vi.restoreAllMocks()
})

describe('YouPI PG UPI Checkout & Admin Visibility', () => {
  it('opens YouPI modal, handles failure retry while keeping HOLD, and redirects on confirmed payment', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    const createdKeys: string[] = []
    let attempt = 0
    const payMock = vi.fn((opts: Record<string, unknown>) => {
      if (attempt === 1) {
        ;(opts.onFailed as ((res: unknown) => void) | undefined)?.({ status: 'FAILED' })
      } else {
        ;(opts.handler as ((res: unknown) => void) | undefined)?.({ status: 'OBSERVED_SUCCESS' })
      }
      return { close: vi.fn() }
    })
    window.Youpi = { pay: payMock }

    server.use(
      http.get('*/api/v1/bookings/42', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_HOLD_DETAIL,
          serverTime: '2099-01-01T00:00:00Z',
          holdExpiresAt: '2099-01-01T00:10:00Z',
        }),
      ),
      http.get('*/api/v1/payments/youpi/config', () =>
        HttpResponse.json({ enabled: true, portalUrl: 'http://localhost:7000' }),
      ),
      http.post('*/api/v1/payments/youpi/create-order', ({ request }) => {
        attempt += 1
        createdKeys.push(request.headers.get('Idempotency-Key') ?? '')
        return HttpResponse.json({
          paymentId: 900 + attempt,
          bookingId: 42,
          bookingReference: 'CP-BK-42',
          youpiPaymentId: `yp-uuid-${attempt}`,
          youpiOrderId: `CP-BK-42-A${attempt}`,
          checkoutUrl: `http://localhost:7000/checkout/yp-uuid-${attempt}`,
          portalUrl: 'http://localhost:7000',
          amount: 550,
          amountPaise: 55000,
          currency: 'INR',
          paymentStatus: 'PENDING',
          paymentMode: 'YOUPI',
          providerCode: 'YOUPI_PG',
          bookingStatus: 'HOLD',
          transactionRef: `YPI-REF-${attempt}`,
          holdExpiresAt: '2099-01-01T00:10:00Z',
          createdAt: '2099-01-01T00:00:00Z',
        })
      }),
      http.get('*/api/v1/payments/youpi/901', () =>
        HttpResponse.json({
          paymentId: 901,
          bookingId: 42,
          bookingReference: 'CP-BK-42',
          bookingStatus: 'HOLD',
          paymentStatus: 'FAILED',
          paymentMode: 'YOUPI',
          providerCode: 'YOUPI_PG',
          amount: 550,
          transactionRef: 'YPI-REF-1',
          createdAt: '2099-01-01T00:00:00Z',
          paidAt: null,
        }),
      ),
      http.get('*/api/v1/payments/youpi/902', () =>
        HttpResponse.json({
          paymentId: 902,
          bookingId: 42,
          bookingReference: 'CP-BK-42',
          bookingStatus: 'CONFIRMED',
          paymentStatus: 'SUCCESS',
          paymentMode: 'YOUPI',
          providerCode: 'YOUPI_PG',
          externalPaymentId: 'yp-uuid-2',
          utr: '432198765432',
          settlementState: 'NOT_RECONCILED',
          amount: 550,
          transactionRef: 'YPI-REF-2',
          createdAt: '2099-01-01T00:01:00Z',
          paidAt: '2099-01-01T00:01:15Z',
          ticketCode: 'TKT-YOUPI-42',
        }),
      ),
      http.get('*/api/v1/bookings/42/confirmation', () =>
        HttpResponse.json({ ...MOCK_BOOKING_CONFIRMED_DETAIL, ticketSummary: MOCK_TICKET_M_TICKET }),
      ),
      http.get('*/api/v1/bookings/42/ticket', () => HttpResponse.json(MOCK_TICKET_M_TICKET)),
    )

    renderAsUser('/payment/42', 'USER')

    const payBtn = await screen.findByRole('button', { name: /Pay with UPI/i })
    expect(screen.getByRole('heading', { name: /UPI Payment/i })).toBeInTheDocument()
    expect(screen.queryByText(/Demo Payment Sandbox/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Simulate Success/i })).not.toBeInTheDocument()
    fireEvent.click(payBtn)

    expect(await screen.findByRole('alert')).toHaveTextContent(/still on hold/i)
    const retryBtn = await screen.findByRole('button', { name: /Retry Pay with UPI/i })
    fireEvent.click(retryBtn)

    await waitFor(() => expect(screen.getByTestId('loc-echo')).toHaveTextContent('/bookings/42/confirmation'))
    expect(payMock).toHaveBeenCalledTimes(2)
    expect(createdKeys).toHaveLength(2)
    expect(createdKeys[0]).not.toBe(createdKeys[1])
  })

  it('shows YouPI PG UPI instead of Demo Payment Method on CheckoutPage when YouPI is enabled', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    server.use(
      http.get('*/api/v1/bookings/42', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_HOLD_DETAIL,
          serverTime: '2099-01-01T00:00:00Z',
          holdExpiresAt: '2099-01-01T00:10:00Z',
        }),
      ),
      http.get('*/api/v1/users/me', () =>
        HttpResponse.json({
          userId: 5,
          name: 'Aarav',
          email: 'aarav@cinepulse.local',
          phone: '+919876543210',
          ticketMode: 'M_TICKET',
          whatsappNumber: '+919876543210',
          whatsappOptIn: true,
        }),
      ),
      http.get('*/api/v1/payments/youpi/config', () =>
        HttpResponse.json({ enabled: true, portalUrl: 'http://localhost:7000' }),
      ),
    )

    renderAsUser('/checkout/42', 'USER')

    expect(await screen.findByText(/Payment Method — YouPI PG \(UPI\)/i)).toBeInTheDocument()
    expect(screen.queryByText(/Demo Payment Method/i)).not.toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: /Proceed to UPI Payment/i }).length).toBeGreaterThanOrEqual(1)
  })

  it('displays NEEDS_REFUND warning when late YouPI payment arrives after hold expiry', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    window.Youpi = {
      pay: vi.fn((opts: Record<string, unknown>) => {
        ;(opts.handler as ((res: unknown) => void) | undefined)?.({ status: 'OBSERVED_SUCCESS' })
        return { close: vi.fn() }
      }),
    }

    server.use(
      http.get('*/api/v1/bookings/42', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_HOLD_DETAIL,
          serverTime: '2099-01-01T00:00:00Z',
          holdExpiresAt: '2099-01-01T00:10:00Z',
        }),
      ),
      http.get('*/api/v1/payments/youpi/config', () =>
        HttpResponse.json({ enabled: true, portalUrl: 'http://localhost:7000' }),
      ),
      http.post('*/api/v1/payments/youpi/create-order', () =>
        HttpResponse.json({
          paymentId: 905,
          bookingId: 42,
          bookingReference: 'CP-BK-42',
          youpiPaymentId: 'yp-late-905',
          youpiOrderId: 'CP-BK-42-A1',
          checkoutUrl: 'http://localhost:7000/checkout/yp-late-905',
          portalUrl: 'http://localhost:7000',
          amount: 550,
          amountPaise: 55000,
          currency: 'INR',
          paymentStatus: 'PENDING',
          paymentMode: 'YOUPI',
          providerCode: 'YOUPI_PG',
          bookingStatus: 'HOLD',
          transactionRef: 'YPI-LATE-905',
          holdExpiresAt: '2099-01-01T00:10:00Z',
          createdAt: '2099-01-01T00:00:00Z',
        }),
      ),
      http.get('*/api/v1/payments/youpi/905', () =>
        HttpResponse.json({
          paymentId: 905,
          bookingId: 42,
          bookingReference: 'CP-BK-42',
          bookingStatus: 'EXPIRED',
          paymentStatus: 'NEEDS_REFUND',
          paymentMode: 'YOUPI',
          providerCode: 'YOUPI_PG',
          externalPaymentId: 'yp-late-905',
          utr: '998877665544',
          settlementState: 'NEEDS_REFUND',
          amount: 550,
          transactionRef: 'YPI-LATE-905',
          createdAt: '2099-01-01T00:00:00Z',
          paidAt: '2099-01-01T00:11:00Z',
        }),
      ),
    )

    renderAsUser('/payment/42', 'USER')
    fireEvent.click(await screen.findByRole('button', { name: /Pay with UPI/i }))

    expect(await screen.findByText(/Late Payment Flagged for Refund/i)).toBeInTheDocument()
    expect(screen.getByText('998877665544')).toBeInTheDocument()
    expect(screen.getByText('YPI-LATE-905')).toBeInTheDocument()
  })

  it('shows YOUPI_PG UTR, settlementState, and NEEDS_REFUND filter in AdminPaymentsPage', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    server.use(
      http.get('*/api/v1/admin/payments', ({ request }) => {
        const url = new URL(request.url)
        const mode = url.searchParams.get('paymentMode')
        const statusFilter = url.searchParams.get('paymentStatus')
        const rows = [
          {
            id: 501,
            bookingId: 42,
            bookingReference: 'CP-BK-42',
            userId: 5,
            userName: 'Aarav',
            userEmail: 'aarav@cinepulse.local',
            amount: 550,
            paymentStatus: 'NEEDS_REFUND',
            paymentMethod: 'UPI',
            paymentMode: 'YOUPI',
            providerCode: 'YOUPI_PG',
            transactionRef: 'YPI-REF-501',
            createdAt: '2026-12-13T09:00:00Z',
            paidAt: '2026-12-13T09:11:00Z',
            externalPaymentId: 'yp-501',
            utr: '432198765432',
            settlementState: 'NEEDS_REFUND',
          },
        ].filter((r) => (!mode || r.paymentMode === mode) && (!statusFilter || r.paymentStatus === statusFilter))

        return HttpResponse.json({
          content: rows,
          page: 0,
          size: 20,
          totalElements: rows.length,
          totalPages: 1,
          last: true,
        })
      }),
    )

    renderAsUser('/admin/payments', 'ADMIN')

    fireEvent.change(await screen.findByLabelText('Payment Mode'), { target: { value: 'YOUPI' } })
    expect(await screen.findByText('YPI-REF-501')).toBeInTheDocument()
    expect(screen.getByText('YOUPI_PG')).toBeInTheDocument()
    expect(screen.getByText('UTR: 432198765432')).toBeInTheDocument()
    expect(screen.getAllByText('NEEDS REFUND').length).toBeGreaterThanOrEqual(1)
  })
})
