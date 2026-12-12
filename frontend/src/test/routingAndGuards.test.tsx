import { render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AuthContext, type AuthContextValue } from '../app/auth-context'
import { CityProvider } from '../app/CityProvider'
import { ToastProvider } from '../app/ToastProvider'
import { AppProviders } from '../app/AppProviders'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import {
  ADMIN_ROUTE_TABLE,
  ALL_ROUTE_ENTRIES,
  CUSTOMER_ROUTE_TABLE,
} from '../routes/routeTable'
import { server } from './mswServer'

function LocationEcho() {
  const loc = useLocation()
  return (
    <span data-testid="current-location">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function renderWithMockAuth(
  initialEntries: string[],
  authOverride: Partial<AuthContextValue>,
) {
  const defaultValue: AuthContextValue = {
    status: 'anonymous',
    user: null,
    accessToken: null,
    csrfToken: null,
    login: async () => {
      throw new Error('not implemented')
    },
    register: async () => {
      throw new Error('not implemented')
    },
    logout: async () => {},
    hasRole: (role) => authOverride.user?.role === role,
    ...authOverride,
  }

  return render(
    <MemoryRouter initialEntries={initialEntries}>
      <ToastProvider>
        <CityProvider>
          <AuthContext.Provider value={defaultValue}>
            <LocationEcho />
            <AppRouter />
          </AuthContext.Provider>
        </CityProvider>
      </ToastProvider>
    </MemoryRouter>,
  )
}

function samplePathFor(pattern: string): string {
  if (pattern === '/checkout/:bookingId' || pattern === '/payment/:bookingId' || pattern === '/grab-a-bite/:bookingId') {
    return pattern.replace(':bookingId', '42')
  }
  return pattern
    .replace(':id', '101')
    .replace(':theaterId', '10')
    .replace(':showId', '501')
    .replace(':bookingId', '4')
}

const CUSTOMER_EXPECTED_HEADINGS: Record<string, string | RegExp> = {
  '/': 'Now Showing in Mumbai',
  '/login': 'Sign In to CinePulse',
  '/register': 'Create an Account',
  '/forgot-password': 'Forgot Password',
  '/reset-password': 'Reset Password',
  '/movies': 'Movies',
  '/movies/:id': 'Echoes of Horizon',
  '/movies/:id/showtimes': 'Echoes of Horizon',
  '/cinemas': 'Cinemas in Mumbai',
  '/cinemas/:theaterId/shows': 'CinePulse IMAX Lower Parel',
  '/shows/:showId/seats': 'Echoes of Horizon',
  '/grab-a-bite/:bookingId': 'Grab a Bite',
  '/checkout/:bookingId': 'Booking Summary',
  '/payment/:bookingId': 'Simulated Payment',
  '/bookings': 'Booking History',
  '/bookings/:bookingId': 'Echoes of Horizon',
  '/bookings/:bookingId/confirmation': /Booking Confirmed/i,
  '/bookings/:bookingId/ticket': 'Digital Ticket & Pass',
  '/profile': 'Aarav',
  '/offers': 'Offers Directory',
  '/events': /Events & Live Entertainment/i,
  '/notifications': 'Notifications',
  '/help': 'Help & Support',
  '/admin/login': 'Admin Login',
  '/admin/dashboard': 'Admin Dashboard',
  '/admin/users': 'User Management',
  '/admin/cities': 'City Management',
  '/admin/metadata': /Genre, Language & Format Management/,
  '/admin/movies': 'Movie Management',
  '/admin/theaters': 'Theatre Management',
  '/admin/screens': 'Screen Management',
  '/admin/seats': /Bulk Seat & Category Management/,
  '/admin/shows': /Show Scheduling & Pricing/,
  '/admin/bookings': 'Booking Management',
  '/admin/payments': /Payment Records/i,
  '/admin/refunds': /Refund Records/i,
  '/admin/tickets/validate': /Digital Ticket Scanner & Desk Verify/,
  '/admin/kitchen': /Kitchen & Interval Delivery/,
  '/admin/coupons': 'Coupon Management',
  '/admin/reviews': 'Review Moderation',
  '/admin/audit-logs': 'Audit Logs',
  '/admin/reports': /Reports & Analytics/,
  '/admin/notifications': /Notification & WhatsApp Monitor/,
  '/admin/events': /Events Management/i,
  '/admin/support': /Support Tickets/i,
  '/admin/settings': /System Settings/i,
}

describe('Routing table and guards', () => {
  it('contains unique entries covering all 21 customer paths (24 screens) and all 19 admin modules', () => {
    const paths = ALL_ROUTE_ENTRIES.map((e) => e.path)
    expect(new Set(paths).size).toBe(paths.length)
    expect(CUSTOMER_ROUTE_TABLE.length).toBe(23)
    expect(ADMIN_ROUTE_TABLE.length).toBe(23)
  })

  it('renders all 21 customer routes and all 19 admin modules as real pages with zero placeholders, plus NotFound for unknown routes', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })
    server.use(
      http.post('*/api/v1/users/refresh', () =>
        HttpResponse.json({
          accessToken: 'admin-jwt',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'admin-csrf',
          user: {
            userId: 1,
            name: 'Admin',
            email: 'admin@cinepulse.local',
            role: 'ADMIN',
            ticketMode: 'M_TICKET',
          },
        }),
      ),
    )

    for (const entry of ALL_ROUTE_ENTRIES) {
      const target = samplePathFor(entry.path)
      const { unmount } = render(
        <MemoryRouter initialEntries={[target]}>
          <AppProviders>
            <AppRouter />
          </AppProviders>
        </MemoryRouter>,
      )

      const realHeading = CUSTOMER_EXPECTED_HEADINGS[entry.path]
      expect(realHeading).toBeDefined()
      expect(await screen.findByRole('heading', { name: realHeading })).toBeInTheDocument()
      expect(screen.queryByText(/Placeholder shell for/i)).not.toBeInTheDocument()
      unmount()
    }

    const { unmount } = render(
      <MemoryRouter initialEntries={['/nonexistent-route-999']}>
        <AppProviders skipBootRefresh>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )
    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
    unmount()
  }, 30000)

  it('waits while auth status is loading without premature redirect', () => {
    renderWithMockAuth(['/bookings'], { status: 'loading' })
    expect(screen.getByText('Verifying your session…')).toBeInTheDocument()
    expect(screen.getByTestId('current-location')).toHaveTextContent('/bookings')
  })

  it('redirects anonymous callers cleanly from customer and admin routes with return path', async () => {
    renderWithMockAuth(['/checkout/42?promo=SAVE'], { status: 'anonymous' })
    await waitFor(() => {
      expect(screen.getByTestId('current-location')).toHaveTextContent(
        '/login?next=%2Fcheckout%2F42%3Fpromo%3DSAVE',
      )
    })

    renderWithMockAuth(['/admin/refunds'], { status: 'anonymous' })
    await waitFor(() => {
      expect(screen.getAllByTestId('current-location')[1]).toHaveTextContent(
        '/admin/login?next=%2Fadmin%2Frefunds',
      )
    })
  })

  it('allows USER on protected customer routes and renders 403 Forbidden on admin routes', async () => {
    const userSummary = {
      userId: 10,
      name: 'Customer',
      email: 'user@cinepulse.local',
      role: 'USER',
      ticketMode: 'M_TICKET' as const,
    }

    const { unmount } = renderWithMockAuth(['/bookings'], {
      status: 'authenticated',
      user: userSummary,
      accessToken: 'tok',
    })
    expect(await screen.findByRole('heading', { name: 'Booking History' })).toBeInTheDocument()
    unmount()

    renderWithMockAuth(['/admin/dashboard'], {
      status: 'authenticated',
      user: userSummary,
      accessToken: 'tok',
    })
    expect(
      await screen.findByRole('heading', { name: 'Administrator Access Required' }),
    ).toBeInTheDocument()
  })

  it('allows ADMIN on /admin/dashboard and redirects /admin index to /admin/dashboard', async () => {
    renderWithMockAuth(['/admin'], {
      status: 'authenticated',
      user: {
        userId: 1,
        name: 'Admin',
        email: 'admin@cinepulse.local',
        role: 'ADMIN',
        ticketMode: 'M_TICKET',
      },
      accessToken: 'tok',
    })
    expect(await screen.findByRole('heading', { name: 'Admin Dashboard' })).toBeInTheDocument()
  })
})
