import axe from 'axe-core'
import { render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AuthContext, type AuthContextValue } from '../app/auth-context'
import { CityProvider } from '../app/CityProvider'
import { ToastProvider } from '../app/ToastProvider'
import { Button, FormField, Input, Modal } from '../components/ui'
import { AdminLayout } from '../layouts/AdminLayout'
import { AuthLayout } from '../layouts/AuthLayout'
import { CustomerLayout } from '../layouts/CustomerLayout'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

function renderLayoutWithAuth(
  role: 'USER' | 'ADMIN' | null,
  layout: 'customer' | 'admin' | 'auth' = 'customer',
) {
  const authValue: AuthContextValue = {
    status: role ? 'authenticated' : 'anonymous',
    user: role
      ? {
          userId: role === 'ADMIN' ? 1 : 2,
          name: role === 'ADMIN' ? 'Admin User' : 'Aarav',
          email: role === 'ADMIN' ? 'admin@cinepulse.local' : 'aarav@cinepulse.local',
          role,
          ticketMode: 'M_TICKET',
        }
      : null,
    accessToken: role ? 'token-123' : null,
    csrfToken: role ? 'csrf-123' : null,
    login: async () => {
      throw new Error('unused')
    },
    register: async () => {
      throw new Error('unused')
    },
    logout: async () => {},
    hasRole: (check) => role === check,
  }

  return render(
    <MemoryRouter initialEntries={[layout === 'admin' ? '/admin/dashboard' : '/']}>
      <ToastProvider>
        <CityProvider>
          <AuthContext.Provider value={authValue}>
            <Routes>
              <Route
                element={
                  layout === 'customer' ? (
                    <CustomerLayout />
                  ) : layout === 'admin' ? (
                    <AdminLayout />
                  ) : (
                    <AuthLayout />
                  )
                }
              >
                <Route
                  path="*"
                  element={
                    <section aria-label="Sample page body">
                      <h1>Page Heading</h1>
                      <FormField label="Email" htmlFor="sample-email">
                        <Input id="sample-email" />
                      </FormField>
                      <Button>Continue</Button>
                    </section>
                  }
                />
              </Route>
            </Routes>
          </AuthContext.Provider>
        </CityProvider>
      </ToastProvider>
    </MemoryRouter>,
  )
}

async function expectNoCriticalAxeViolations(container: HTMLElement) {
  const results = await axe.run(container)
  const severe = results.violations.filter(
    (v) => v.impact === 'critical' || v.impact === 'serious',
  )
  expect(severe).toEqual([])
}

describe('Responsive layouts, Admin nav visibility & Accessibility', () => {
  it('renders desktop two-tier nav when matchMedia matches >= 768px and hides Admin link for USER', () => {
    setDesktopViewport(true)
    renderLayoutWithAuth('USER', 'customer')

    expect(screen.getByRole('navigation', { name: 'Primary navigation' })).toBeInTheDocument()
    expect(
      screen.queryByRole('navigation', { name: 'Mobile bottom navigation' }),
    ).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Movies' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Admin' })).not.toBeInTheDocument()
  })

  it('shows Admin nav link ONLY when role === ADMIN on desktop and mobile', () => {
    setDesktopViewport(true)
    const { unmount } = renderLayoutWithAuth('ADMIN', 'customer')
    expect(screen.getByRole('link', { name: 'Admin' })).toHaveAttribute(
      'href',
      '/admin/dashboard',
    )
    unmount()

    setDesktopViewport(false)
    renderLayoutWithAuth('ADMIN', 'customer')
    expect(
      screen.getByRole('navigation', { name: 'Mobile bottom navigation' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Admin' })).toBeInTheDocument()
  })

  it('displays unread notifications badge when authenticated', async () => {
    server.use(
      http.get('*/api/v1/notifications/me', () =>
        HttpResponse.json({
          content: [
            {
              id: 1,
              bookingId: 10,
              eventType: 'BOOKING_CONFIRMED',
              channel: 'IN_APP',
              deliveryMode: 'MOCK',
              status: 'DELIVERED',
              renderedMessage: 'Confirmed',
              inAppRead: false,
              createdAt: '2026-12-07T00:00:00Z',
              sentAt: null,
              deliveredAt: null,
              failureReason: null,
            },
            {
              id: 2,
              bookingId: 11,
              eventType: 'BOOKING_CONFIRMED',
              channel: 'IN_APP',
              deliveryMode: 'MOCK',
              status: 'DELIVERED',
              renderedMessage: 'Read',
              inAppRead: true,
              createdAt: '2026-12-07T00:00:00Z',
              sentAt: null,
              deliveredAt: null,
              failureReason: null,
            },
          ],
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
          last: true,
        }),
      ),
    )

    setDesktopViewport(true)
    renderLayoutWithAuth('USER', 'customer')

    await waitFor(() => {
      expect(screen.getByRole('link', { name: 'Notifications (1 unread)' })).toBeInTheDocument()
    })
  })

  it('passes axe-core checks with zero critical/serious violations across layouts and Modal', async () => {
    setDesktopViewport(true)
    const customerDesktop = renderLayoutWithAuth('ADMIN', 'customer')
    await expectNoCriticalAxeViolations(customerDesktop.container)
    customerDesktop.unmount()

    setDesktopViewport(false)
    const customerMobile = renderLayoutWithAuth('USER', 'customer')
    await expectNoCriticalAxeViolations(customerMobile.container)
    customerMobile.unmount()

    const adminRender = renderLayoutWithAuth('ADMIN', 'admin')
    await expectNoCriticalAxeViolations(adminRender.container)
    adminRender.unmount()

    const authRender = renderLayoutWithAuth(null, 'auth')
    await expectNoCriticalAxeViolations(authRender.container)
    authRender.unmount()

    const modalRender = render(
      <Modal open onClose={() => {}} title="Accessibility Modal">
        <FormField label="Reason" htmlFor="modal-reason" hint="Minimum 10 characters">
          <Input id="modal-reason" />
        </FormField>
      </Modal>,
    )
    await expectNoCriticalAxeViolations(modalRender.container)
    modalRender.unmount()
  })
})
