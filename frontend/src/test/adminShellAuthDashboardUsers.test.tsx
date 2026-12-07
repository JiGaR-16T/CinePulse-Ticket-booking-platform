import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import axe from 'axe-core'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { can } from '../features/admin'
import { AppRouter } from '../routes/AppRouter'
import { MOCK_ADMIN_USERS, MOCK_DASHBOARD_STATS } from './fixtures'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

function LocationEcho() {
  const loc = useLocation()
  return (
    <span data-testid="loc-echo">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function mockAdminRefresh(userId = 1, role: 'ADMIN' | 'USER' = 'ADMIN') {
  server.use(
    http.post('*/api/v1/users/refresh', () =>
      HttpResponse.json({
        accessToken: `${role.toLowerCase()}-jwt`,
        tokenType: 'Bearer',
        expiresInSec: 900,
        csrfToken: `${role.toLowerCase()}-csrf`,
        user: {
          userId,
          name: role === 'ADMIN' ? 'Admin' : 'Aarav',
          email: role === 'ADMIN' ? 'admin@cinepulse.local' : 'aarav@cinepulse.local',
          role,
          ticketMode: 'M_TICKET',
        },
      }),
    ),
  )
}

describe('Admin Shell, Login (5.1), Dashboard (5.2) & Users (5.3)', () => {
  it('supports grouped AdminLayout navigation, breadcrumbs, mobile drawer (390px), and can() helper', async () => {
    expect(can('cities:manage', 'ADMIN')).toBe(true)
    expect(can('cities:manage', 'USER')).toBe(false)
    expect(can('cities:manage')).toBe(true)

    setDesktopViewport(false)
    mockAdminRefresh(1, 'ADMIN')

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/dashboard']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByRole('heading', { name: 'Admin Dashboard' })).toBeInTheDocument()
    const breadcrumb = screen.getByRole('navigation', { name: 'Breadcrumb' })
    expect(within(breadcrumb).getByText('Admin Dashboard')).toBeInTheDocument()

    const menuBtn = screen.getByRole('button', { name: 'Open admin navigation' })
    fireEvent.click(menuBtn)
    const drawer = await screen.findByRole('dialog', { name: 'Admin Modules' })
    expect(within(drawer).getByText('Catalog')).toBeInTheDocument()
    expect(within(drawer).getByText('Monitoring')).toBeInTheDocument()
    expect(within(drawer).queryByText('P21')).not.toBeInTheDocument()

    fireEvent.click(within(drawer).getByRole('button', { name: 'Close drawer' }))
    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })

  it('handles AdminLogin 401/403/429 errors, rejects USER login with immediate logout, and redirects ADMIN cleanly', async () => {
    let logoutCalled = false

    server.use(
      http.post('*/api/v1/users/login', async ({ request }) => {
        const body = (await request.json()) as { email: string; password: string }
        if (body.email === 'bad@cinepulse.local') {
          return HttpResponse.json(
            { status: 401, code: 'BAD_CREDENTIALS', detail: 'Bad credentials' },
            { status: 401 },
          )
        }
        if (body.email === 'locked@cinepulse.local') {
          return HttpResponse.json(
            { status: 403, code: 'ACCOUNT_DISABLED', detail: 'Disabled' },
            { status: 403 },
          )
        }
        if (body.email === 'rate@cinepulse.local') {
          return HttpResponse.json(
            { status: 429, code: 'TOO_MANY_REQUESTS', detail: 'Slow down' },
            { status: 429, headers: { 'Retry-After': '15' } },
          )
        }
        if (body.email === 'aarav@cinepulse.local') {
          return HttpResponse.json({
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
          })
        }
        return HttpResponse.json({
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
        })
      }),
      http.post('*/api/v1/users/logout', () => {
        logoutCalled = true
        return HttpResponse.json({ ok: true })
      }),
    )

    render(
      <MemoryRouter initialEntries={['/admin/login?next=%2Fadmin%2Fusers']}>
        <AppProviders skipBootRefresh>
          <LocationEcho />
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    const emailInput = await screen.findByLabelText(/Admin Email/i)
    const passwordInput = screen.getByLabelText(/^Password/i)
    const submitBtn = screen.getByRole('button', { name: /Sign In to Admin Panel/i })

    fireEvent.change(emailInput, { target: { value: 'bad@cinepulse.local' } })
    fireEvent.change(passwordInput, { target: { value: 'WrongPass1' } })
    fireEvent.click(submitBtn)
    expect(await screen.findByText('Invalid email or password')).toBeInTheDocument()

    fireEvent.change(emailInput, { target: { value: 'locked@cinepulse.local' } })
    fireEvent.click(submitBtn)
    expect(await screen.findByText('Account is deactivated')).toBeInTheDocument()

    fireEvent.change(emailInput, { target: { value: 'aarav@cinepulse.local' } })
    fireEvent.click(submitBtn)
    expect(await screen.findByText('This account does not have administrator access')).toBeInTheDocument()
    await waitFor(() => expect(logoutCalled).toBe(true))
    expect(screen.getByTestId('loc-echo')).toHaveTextContent('/admin/login')

    fireEvent.change(emailInput, { target: { value: 'admin@cinepulse.local' } })
    fireEvent.click(submitBtn)
    expect(await screen.findByRole('heading', { name: 'User Management' })).toBeInTheDocument()
    expect(screen.getByTestId('loc-echo')).toHaveTextContent('/admin/users')

    const { unmount } = render(
      <MemoryRouter initialEntries={['/admin/login']}>
        <AppProviders skipBootRefresh>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )
    const emailInputs = screen.getAllByLabelText(/Admin Email/i)
    const pwInputs = screen.getAllByLabelText(/^Password/i)
    fireEvent.change(emailInputs[emailInputs.length - 1], { target: { value: 'rate@cinepulse.local' } })
    fireEvent.change(pwInputs[pwInputs.length - 1], { target: { value: 'Test1234' } })
    const btns = screen.getAllByRole('button', { name: /Sign In to Admin Panel/i })
    fireEvent.click(btns[btns.length - 1])
    expect(await screen.findByText(/Too many login attempts/i)).toBeInTheDocument()
    unmount()
  })

  it('renders AdminDashboard KPIs, accessible SVG & table chart, invalid range guard, empty range, and axe', async () => {
    mockAdminRefresh(1, 'ADMIN')
    let statsRequests = 0

    server.use(
      http.get('*/api/v1/admin/dashboard/stats', ({ request }) => {
        statsRequests += 1
        const url = new URL(request.url)
        if (url.searchParams.get('from') === '2026-01-01') {
          return HttpResponse.json({
            ...MOCK_DASHBOARD_STATS,
            from: '2026-01-01',
            to: '2026-01-05',
            grossRevenue: 0,
            refundedAmount: 0,
            netRevenue: 0,
            bookingsCount: 0,
            ticketsSold: 0,
            occupancyPercent: 0,
            dailyTrend: [],
            topMovies: [],
          })
        }
        return HttpResponse.json(MOCK_DASHBOARD_STATS)
      }),
    )

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/dashboard']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByText('64.5%')).toBeInTheDocument()
    expect(screen.getByRole('img', { name: 'Daily net revenue bar chart' })).toBeInTheDocument()
    expect(screen.getByText('Daily revenue trend data table')).toBeInTheDocument()
    expect(screen.getAllByText('Echoes of Horizon').length).toBeGreaterThanOrEqual(1)

    const initialCalls = statsRequests
    fireEvent.change(screen.getByLabelText('From Date'), { target: { value: '2026-12-10' } })
    fireEvent.change(screen.getByLabelText('To Date'), { target: { value: '2026-12-01' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply Filters' }))
    expect(screen.getByText('From date must not be after To date.')).toBeInTheDocument()
    expect(statsRequests).toBe(initialCalls)

    fireEvent.change(screen.getByLabelText('From Date'), { target: { value: '2025-01-01' } })
    fireEvent.change(screen.getByLabelText('To Date'), { target: { value: '2026-12-01' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply Filters' }))
    expect(screen.getByText('Date range must not exceed 366 days.')).toBeInTheDocument()
    expect(statsRequests).toBe(initialCalls)

    fireEvent.change(screen.getByLabelText('From Date'), { target: { value: '2026-01-01' } })
    fireEvent.change(screen.getByLabelText('To Date'), { target: { value: '2026-01-05' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply Filters' }))
    expect(await screen.findByText('No activity in selected range')).toBeInTheDocument()

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })

  it('supports AdminUsers filters, detail drawer without password fields, self-action block, status toggle, role change & 409 last-admin error', async () => {
    mockAdminRefresh(1, 'ADMIN')
    let usersList = [...MOCK_ADMIN_USERS]
    const rolePayloads: Record<string, unknown>[] = []

    server.use(
      http.get('*/api/v1/admin/users', ({ request }) => {
        const url = new URL(request.url)
        const role = url.searchParams.get('role')
        const filtered = role ? usersList.filter((u) => u.role === role) : usersList
        return HttpResponse.json({
          content: filtered,
          page: 0,
          size: 12,
          totalElements: filtered.length,
          totalPages: 1,
          last: true,
        })
      }),
      http.patch('*/api/v1/admin/users/:id/status', async ({ params, request }) => {
        const id = Number(params.id)
        const body = (await request.json()) as { isActive: boolean }
        usersList = usersList.map((u) =>
          u.userId === id ? { ...u, isActive: body.isActive, authzVersion: u.authzVersion + 1 } : u,
        )
        const target = usersList.find((u) => u.userId === id)!
        return HttpResponse.json({
          userId: id,
          email: target.email,
          role: target.role,
          isActive: target.isActive,
          authzVersion: target.authzVersion,
          updatedAt: '2026-12-07T12:00:00Z',
        })
      }),
      http.patch('*/api/v1/admin/users/:id/role', async ({ params, request }) => {
        const id = Number(params.id)
        const body = (await request.json()) as { roleName: string; reason?: string }
        rolePayloads.push(body)
        if (body.reason === 'trigger-conflict') {
          return HttpResponse.json(
            {
              status: 409,
              code: 'ADMIN_ROLE_CONFLICT',
              detail: 'Cannot demote the last active administrator',
            },
            { status: 409 },
          )
        }
        usersList = usersList.map((u) =>
          u.userId === id ? { ...u, role: body.roleName, authzVersion: u.authzVersion + 1 } : u,
        )
        const target = usersList.find((u) => u.userId === id)!
        return HttpResponse.json({
          userId: id,
          email: target.email,
          previousRole: 'USER',
          role: target.role,
          authzVersion: target.authzVersion,
          updatedAt: '2026-12-07T12:01:00Z',
        })
      }),
    )

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/users']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByText('admin@cinepulse.local')).toBeInTheDocument()
    const deactivateButtons = screen.getAllByRole('button', { name: 'Deactivate' })
    const changeRoleButtons = screen.getAllByRole('button', { name: 'Change Role' })

    expect(deactivateButtons[0]).toBeDisabled()
    expect(changeRoleButtons[0]).toBeDisabled()
    expect(deactivateButtons[1]).toBeEnabled()
    expect(changeRoleButtons[1]).toBeEnabled()

    const detailBtns = screen.getAllByRole('button', { name: 'Details' })
    fireEvent.click(detailBtns[1])
    const drawer = await screen.findByRole('dialog', { name: 'User Account Details' })
    expect(within(drawer).getByText('aarav@cinepulse.local')).toBeInTheDocument()
    expect(within(drawer).queryByText(/password/i)).not.toBeInTheDocument()
    fireEvent.click(within(drawer).getByRole('button', { name: 'Close drawer' }))

    fireEvent.click(deactivateButtons[1])
    const confirmModal = await screen.findByRole('dialog', { name: 'Deactivate User Account?' })
    fireEvent.click(within(confirmModal).getByRole('button', { name: 'Deactivate' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Deactivate User Account?' })).not.toBeInTheDocument())
    expect(await screen.findByText('Inactive')).toBeInTheDocument()

    fireEvent.click(screen.getAllByRole('button', { name: 'Change Role' })[1])
    const roleDialog = await screen.findByRole('dialog', { name: /Change Role — aarav/ })
    fireEvent.change(within(roleDialog).getByLabelText(/Audit Reason/i), {
      target: { value: 'trigger-conflict' },
    })
    fireEvent.click(within(roleDialog).getByRole('button', { name: 'Update Role' }))
    expect(await within(roleDialog).findByText(/Cannot demote the last active administrator/)).toBeInTheDocument()

    fireEvent.change(within(roleDialog).getByLabelText(/Audit Reason/i), { target: { value: '' } })
    fireEvent.click(within(roleDialog).getByRole('button', { name: 'Update Role' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: /Change Role/ })).not.toBeInTheDocument())
    expect(rolePayloads[rolePayloads.length - 1]).toEqual({ roleName: 'ADMIN', reason: undefined })
    expect(rolePayloads[rolePayloads.length - 1]).not.toHaveProperty('actorAdminId')

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })
})
