import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { FoodOrderTracker } from '../features/booking/FoodOrderTracker'
import { SeatPovPreview } from '../features/booking/SeatPovPreview'
import { TrailerModal } from '../features/discovery/TrailerModal'
import { extractAmbientPalette } from '../lib/ambientColor'
import { GrabABitePage } from '../pages/customer/GrabABitePage'
import { MOCK_BOOKING_HOLD_DETAIL } from './fixtures'
import { server } from './mswServer'

function LocEcho() {
  const loc = useLocation()
  return <span data-testid="loc">{loc.pathname}</span>
}

describe('Immersive Booking Experience Features', () => {
  it('supports GrabABite quantity +/- and Skip straight to checkout', async () => {
    let putCalled = false
    server.use(
      http.get('*/api/v1/bookings/42', () => HttpResponse.json(MOCK_BOOKING_HOLD_DETAIL)),
      http.put('*/api/v1/bookings/42/food', () => {
        putCalled = true
        return new HttpResponse(null, { status: 204 })
      }),
    )

    render(
      <MemoryRouter initialEntries={['/grab-a-bite/42']}>
        <AppProviders>
          <Routes>
            <Route path="/grab-a-bite/:bookingId" element={<GrabABitePage />} />
            <Route path="/checkout/:bookingId" element={<LocEcho />} />
          </Routes>
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByText('Salted Popcorn')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '+ Add' }))
    expect(screen.getByText(/1 snack item/i)).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Skip' }))
    await waitFor(() => expect(putCalled).toBe(true))
    await waitFor(() => expect(screen.getByTestId('loc')).toHaveTextContent('/checkout/42'))
  })

  it('opens youtube-nocookie TrailerModal lazily and unmounts on close', () => {
    const { rerender } = render(
      <TrailerModal
        open={false}
        onClose={() => {}}
        movieTitle="Interstellar"
        trailerUrl="https://www.youtube.com/watch?v=zSWdZVtXT7E"
      />,
    )
    expect(screen.queryByTitle('Interstellar trailer')).not.toBeInTheDocument()

    rerender(
      <TrailerModal
        open={true}
        onClose={() => {}}
        movieTitle="Interstellar"
        trailerUrl="https://www.youtube.com/watch?v=zSWdZVtXT7E"
      />,
    )
    const iframe = screen.getByTitle('Interstellar trailer') as HTMLIFrameElement
    expect(iframe.src).toContain('youtube-nocookie.com/embed/zSWdZVtXT7E')
  })

  it('computes distinct POV verdicts for front vs center vs side seats', () => {
    const rowsOrder = Array.from({ length: 18 }, (_, i) => String.fromCharCode(65 + i))
    const frontSeat = {
      seatId: 1, screenId: 1, label: 'A5', row: 'A', number: '5', column: 5,
      categoryId: 1, categoryName: 'Classic', price: 180, effectiveStatus: 'AVAILABLE' as const,
    }
    const centerSeat = {
      seatId: 2, screenId: 1, label: 'Q10', row: 'Q', number: '10', column: 10,
      categoryId: 2, categoryName: 'Prime', price: 300, effectiveStatus: 'AVAILABLE' as const,
    }
    const sideSeat = {
      seatId: 3, screenId: 1, label: 'N30', row: 'N', number: '30', column: 30,
      categoryId: 2, categoryName: 'Prime', price: 300, effectiveStatus: 'AVAILABLE' as const,
    }

    const { rerender } = render(
      <SeatPovPreview seat={frontSeat} rowsOrder={rowsOrder} maxColumn={20} />,
    )
    expect(screen.getByText('Too close - neck strain')).toBeInTheDocument()

    rerender(<SeatPovPreview seat={centerSeat} rowsOrder={rowsOrder} maxColumn={20} />)
    expect(screen.getByText('Ideal view')).toBeInTheDocument()

    rerender(<SeatPovPreview seat={sideSeat} rowsOrder={rowsOrder} maxColumn={20} />)
    expect(screen.getByText('Side angle - picture skewed')).toBeInTheDocument()
  })

  it('renders FoodOrderTracker statuses and falls back safely on ambient color extraction', async () => {
    const palette = await extractAmbientPalette('https://external.invalid/poster.jpg')
    expect(palette.accentHex).toBe('#BE123C')

    render(
      <MemoryRouter>
        <AppProviders>
          <FoodOrderTracker
            bookingId={42}
            initialOrder={{
              id: 7,
              bookingId: 42,
              bookingReference: 'CP-123',
              movieTitle: 'Interstellar',
              theaterName: 'CinePulse IMAX',
              screenName: 'Audi 1',
              showStartAt: new Date(Date.now() + 3600_000).toISOString(),
              orderType: 'INTERVAL_SEAT_DELIVERY',
              deliverySeatId: 10,
              deliverySeatLabel: 'G14',
              foodSubtotal: 420,
              deliveryFee: 25,
              foodTotal: 445,
              status: 'PREPARING',
              scheduledDeliveryAt: new Date(Date.now() + 7200_000).toISOString(),
              cutoffAt: new Date(Date.now() + 2700_000).toISOString(),
              refundedAmount: 0,
              items: [
                { id: 1, foodItemId: 1, foodComboId: null, itemName: 'Salted Popcorn', unitPrice: 210, quantity: 2, lineTotal: 420 },
              ],
              history: [],
            }}
          />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(screen.getByText(/Delivering to Seat G14 at Interval/i)).toBeInTheDocument()
    expect(screen.getByText(/Popping Fresh/i)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Cancel Food Order/i })).not.toBeInTheDocument()
  })
})
