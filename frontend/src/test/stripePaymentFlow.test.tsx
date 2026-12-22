import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { clearAllActionIdempotencyKeys } from '../lib/idempotency'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import { MOCK_BOOKING_HOLD_DETAIL } from './fixtures'
import { server } from './mswServer'

const confirmPaymentMock = vi.fn()

vi.mock('@stripe/stripe-js', () => ({
  loadStripe: vi.fn(async () => ({})),
}))

vi.mock('@stripe/react-stripe-js', async () => {
  const React = await import('react')
  return {
    Elements: ({ children }: { children: React.ReactNode }) => (
      <div data-testid="stripe-elements">{children}</div>
    ),
    PaymentElement: ({ onReady }: { onReady?: () => void }) => {
      React.useEffect(() => {
        onReady?.()
      }, [onReady])
      return <div data-testid="stripe-payment-element">Stripe Card Form</div>
    },
    useStripe: () => ({
      confirmPayment: confirmPaymentMock,
    }),
    useElements: () => ({}),
  }
})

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

describe('Stripe Test Mode Payment Flow', () => {
  beforeEach(() => {
    clearAllActionIdempotencyKeys()
    confirmPaymentMock.mockReset()
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    server.use(
      http.get('*/api/v1/bookings/42', () =>
        HttpResponse.json({
          ...MOCK_BOOKING_HOLD_DETAIL,
          serverTime: '2099-01-01T00:00:00Z',
          holdExpiresAt: '2099-01-01T00:10:00Z',
        }),
      ),
      http.get('*/api/v1/payments/stripe/config', () =>
        HttpResponse.json({
          enabled: true,
          publishableKey: 'pk_test_dummy',
          testMode: true,
        }),
      ),
      http.post('*/api/v1/payments/stripe/create-intent', () =>
        HttpResponse.json({
          paymentId: 91,
          bookingId: 42,
          bookingReference: 'CP-HOLD-42',
          paymentIntentId: 'pi_test_91',
          clientSecret: 'pi_test_91_secret_xyz',
          amount: 220,
          amountPaise: 22000,
          currency: 'inr',
          paymentStatus: 'PENDING',
          paymentMode: 'STRIPE',
          providerCode: 'STRIPE',
          bookingStatus: 'HOLD',
          transactionRef: 'STR-TXN-91',
          holdExpiresAt: '2099-01-01T00:10:00Z',
          createdAt: '2099-01-01T00:00:00Z',
        }),
      ),
    )
  })

  it('shows Stripe test mode badge, handles decline & retry, then polls status to confirmation', async () => {
    let statusCalls = 0
    server.use(
      http.get('*/api/v1/payments/stripe/91', () => {
        statusCalls += 1
        return HttpResponse.json({
          paymentId: 91,
          bookingId: 42,
          bookingReference: 'CP-HOLD-42',
          bookingStatus: statusCalls >= 2 ? 'CONFIRMED' : 'HOLD',
          paymentStatus: statusCalls >= 2 ? 'SUCCESS' : 'PENDING',
          paymentMode: 'STRIPE',
          providerCode: 'STRIPE',
          paymentIntentId: 'pi_test_91',
          settlementState: statusCalls >= 2 ? 'SUCCEEDED' : 'PENDING',
          amount: 220,
          transactionRef: 'STR-TXN-91',
          createdAt: '2099-01-01T00:00:00Z',
          paidAt: statusCalls >= 2 ? '2099-01-01T00:01:00Z' : null,
          ticketCode: statusCalls >= 2 ? 'TKT-91' : null,
        })
      }),
    )

    confirmPaymentMock
      .mockResolvedValueOnce({ error: { message: 'Your card was declined.' } })
      .mockResolvedValueOnce({ paymentIntent: { id: 'pi_test_91', status: 'succeeded' } })

    renderAuthRoute('/payment/42')

    expect(await screen.findByText('Stripe test mode')).toBeInTheDocument()
    expect(await screen.findByTestId('stripe-payment-element')).toBeInTheDocument()

    // First attempt declines -> wait until PaymentElement enables Pay button, then click
    const payBtn = await screen.findByRole('button', { name: /Pay ₹220/i })
    await waitFor(() => expect(payBtn).not.toBeDisabled())
    fireEvent.click(payBtn)
    expect(await screen.findByText('Your card was declined.')).toBeInTheDocument()

    // Second attempt succeeds -> polls backend status until CONFIRMED -> redirects
    fireEvent.click(payBtn)
    await waitFor(
      () => {
        expect(screen.getByTestId('loc-echo')).toHaveTextContent('/bookings/42/confirmation')
      },
      { timeout: 5000 },
    )
    expect(confirmPaymentMock).toHaveBeenCalledWith(
      expect.objectContaining({ redirect: 'if_required' }),
    )
    expect(statusCalls).toBeGreaterThanOrEqual(2)
  })

  it('shows HoldExpiredModal when backend returns HOLD_EXPIRED on create-intent', async () => {
    server.use(
      http.post('*/api/v1/payments/stripe/create-intent', () =>
        HttpResponse.json(
          { status: 409, code: 'HOLD_EXPIRED', title: 'Conflict', detail: 'Hold expired' },
          { status: 409 },
        ),
      ),
    )

    renderAuthRoute('/payment/42')
    expect(
      await screen.findByRole('dialog', { name: 'Your 10-minute seat hold has expired' }),
    ).toBeInTheDocument()
  })

  it('shows NEEDS_REFUND screen when late payment arrives after hold expiry', async () => {
    confirmPaymentMock.mockResolvedValueOnce({
      paymentIntent: { id: 'pi_test_91', status: 'succeeded' },
    })
    server.use(
      http.get('*/api/v1/payments/stripe/91', () =>
        HttpResponse.json({
          paymentId: 91,
          bookingId: 42,
          bookingReference: 'CP-HOLD-42',
          bookingStatus: 'EXPIRED',
          paymentStatus: 'NEEDS_REFUND',
          paymentMode: 'STRIPE',
          providerCode: 'STRIPE',
          paymentIntentId: 'pi_test_91',
          settlementState: 'NEEDS_REFUND',
          amount: 220,
          transactionRef: 'STR-TXN-91',
          createdAt: '2099-01-01T00:00:00Z',
          paidAt: '2099-01-01T00:11:00Z',
          ticketCode: null,
        }),
      ),
    )

    renderAuthRoute('/payment/42')
    expect(await screen.findByTestId('stripe-payment-element')).toBeInTheDocument()
    const latePayBtn = await screen.findByRole('button', { name: /Pay ₹220/i })
    await waitFor(() => expect(latePayBtn).not.toBeDisabled())
    fireEvent.click(latePayBtn)
    expect(await screen.findByText('Late Payment Flagged for Refund')).toBeInTheDocument()
    expect(screen.getByText('NEEDS REFUND')).toBeInTheDocument()
  })
})
