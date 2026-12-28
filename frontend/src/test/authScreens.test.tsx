import axe from 'axe-core'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { AppRouter } from '../routes/AppRouter'
import { server } from './mswServer'

function LocationBar() {
  const loc = useLocation()
  return (
    <span data-testid="loc-echo">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function renderAuthRoute(route: string) {
  return render(
    <MemoryRouter initialEntries={[route]}>
      <AppProviders skipBootRefresh>
        <LocationBar />
        <AppRouter />
      </AppProviders>
    </MemoryRouter>,
  )
}

describe('Auth screens (4.3 Login, 4.4 Register, 4.5 Forgot/Reset)', () => {
  it('handles Login validation, show/hide toggle, 401/403/429 with Retry-After, and safe redirect vs open-redirect block', async () => {
    const view = renderAuthRoute('/login?next=%2Fshows%2F42%2Fseats%3Fcount%3D2')
    expect(await screen.findByRole('heading', { name: 'Sign In to CinePulse' })).toBeInTheDocument()

    // Password toggle
    const pwdInput = screen.getByLabelText(/Password/i, { selector: 'input' })
    expect(pwdInput).toHaveAttribute('type', 'password')
    fireEvent.click(screen.getByRole('button', { name: 'Show password' }))
    expect(pwdInput).toHaveAttribute('type', 'text')

    // Client-side validation
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))
    expect(await screen.findByText('Email is required')).toBeInTheDocument()
    expect(screen.getByText('Password is required')).toBeInTheDocument()

    // 401 Unauthorized
    server.use(
      http.post('*/api/v1/users/login', () =>
        HttpResponse.json(
          { status: 401, code: 'INVALID_CREDENTIALS', title: 'Unauthorized', detail: 'Bad creds' },
          { status: 401 },
        ),
      ),
    )
    fireEvent.change(screen.getByLabelText(/Email/i), { target: { value: 'user@cinepulse.local' } })
    fireEvent.change(pwdInput, { target: { value: 'Secret1234' } })
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid email or password')
    expect(screen.getByRole('alert')).not.toHaveTextContent('Secret1234')
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)

    // 403 Account deactivated
    server.use(
      http.post('*/api/v1/users/login', () =>
        HttpResponse.json(
          { status: 403, code: 'ACCOUNT_DEACTIVATED', title: 'Forbidden', detail: 'Disabled' },
          { status: 403 },
        ),
      ),
    )
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Account is deactivated')

    // 429 Too Many Requests with Retry-After header
    server.use(
      http.post('*/api/v1/users/login', () =>
        HttpResponse.json(
          { status: 429, code: 'TOO_MANY_REQUESTS', title: 'Too Many Requests', detail: 'Slow down' },
          { status: 429, headers: { 'Retry-After': '12' } },
        ),
      ),
    )
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Too many login attempts. Try again shortly (12s)',
    )
    expect(screen.getByRole('button', { name: 'Sign In' })).toBeDisabled()
    view.unmount()

    // Successful login redirects to safe internal next, while ignoring open redirect https://evil.com
    server.use(
      http.post('*/api/v1/users/login', () =>
        HttpResponse.json({
          accessToken: 'jwt-ok',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'csrf-ok',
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
    const evilView = renderAuthRoute('/login?next=https%3A%2F%2Fevil.com')
    fireEvent.change(await screen.findByLabelText(/Email/i), {
      target: { value: 'aarav@cinepulse.local' },
    })
    fireEvent.change(screen.getByLabelText(/Password/i, { selector: 'input' }), {
      target: { value: 'User@12345' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/')
    })
    evilView.unmount()

    const safeView = renderAuthRoute('/login?next=%2Fshows%2F501%2Fseats%3Fcount%3D2')
    fireEvent.change(await screen.findByLabelText(/Email/i), {
      target: { value: 'aarav@cinepulse.local' },
    })
    fireEvent.change(screen.getByLabelText(/Password/i, { selector: 'input' }), {
      target: { value: 'User@12345' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/shows/501/seats?count=2')
    })
    safeView.unmount()
  })

  it('validates Register inputs, never sends role fields, maps 409 conflict to email field, and redirects on success', async () => {
    let capturedBody: Record<string, unknown> | null = null
    let callCount = 0

    server.use(
      http.post('*/api/v1/users/register', async ({ request }) => {
        callCount += 1
        capturedBody = (await request.json()) as Record<string, unknown>
        if (callCount === 1) {
          return HttpResponse.json(
            {
              status: 409,
              code: 'DUPLICATE_RESOURCE',
              title: 'Conflict',
              detail: 'Email already exists',
            },
            { status: 409 },
          )
        }
        return HttpResponse.json(
          {
            userId: 99,
            name: 'Meera',
            email: 'meera@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
          { status: 201 },
        )
      }),
    )

    renderAuthRoute('/register')
    expect(await screen.findByRole('heading', { name: 'Create an Account' })).toBeInTheDocument()

    // Invalid password & unchecked terms
    fireEvent.change(screen.getByLabelText(/Full Name/i), { target: { value: 'Meera Nair' } })
    fireEvent.change(screen.getByLabelText(/Email/i), { target: { value: 'meera@cinepulse.local' } })
    fireEvent.change(screen.getByLabelText(/^Password/i, { selector: 'input' }), {
      target: { value: 'onlyletters' },
    })
    fireEvent.change(screen.getByLabelText(/Confirm Password/i, { selector: 'input' }), {
      target: { value: 'mismatch' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Create Account' }))

    expect(
      await screen.findByText('Password must contain at least one letter and one digit'),
    ).toBeInTheDocument()
    expect(screen.getByText('Passwords do not match')).toBeInTheDocument()
    expect(screen.getByText('You must agree to the terms to continue')).toBeInTheDocument()

    // Fix fields and submit -> 409 maps to email
    fireEvent.change(screen.getByLabelText(/WhatsApp Number/i, { selector: 'input' }), {
      target: { value: '9876543210' },
    })
    fireEvent.change(screen.getByLabelText(/^Password/i, { selector: 'input' }), {
      target: { value: 'StrongPass1' },
    })
    fireEvent.change(screen.getByLabelText(/Confirm Password/i, { selector: 'input' }), {
      target: { value: 'StrongPass1' },
    })
    fireEvent.click(screen.getByLabelText(/consent to receive booking confirmations/i))
    fireEvent.click(screen.getByLabelText(/college project demo/i))
    fireEvent.click(screen.getByRole('button', { name: 'Create Account' }))

    expect(
      await screen.findByText('An account with this email already exists'),
    ).toBeInTheDocument()
    expect(capturedBody).toMatchObject({
      whatsappNumber: '+919876543210',
      whatsappOptIn: true,
    })
    expect(capturedBody).not.toHaveProperty('role')
    expect(capturedBody).not.toHaveProperty('roleId')
    expect(capturedBody).not.toHaveProperty('isAdmin')

    // Retry -> 201 Created redirects to /login?registered=1
    fireEvent.click(screen.getByRole('button', { name: 'Create Account' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/login?registered=1')
    })
    expect(await screen.findByText('Account created! Please sign in.')).toBeInTheDocument()
  })

  it('handles Forgot & Reset password with and without devResetToken and handles expired tokens', async () => {
    // 1. Prod mode (no devResetToken) hides Dev-only helper
    server.use(
      http.post('*/api/v1/users/forgot-password', () =>
        HttpResponse.json({
          message: 'If an account exists for that email, password reset instructions have been issued',
        }),
      ),
    )

    const prodView = renderAuthRoute('/forgot-password')
    fireEvent.change(await screen.findByLabelText(/Email/i), {
      target: { value: 'aarav@cinepulse.local' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Send Reset Link' }))
    expect(
      await screen.findByText(/If an account exists for that email/i),
    ).toBeInTheDocument()
    expect(screen.queryByText(/Dev only/i)).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/Reset Token/i)).not.toBeInTheDocument()
    prodView.unmount()

    // 2. Dev mode (devResetToken present) + 410 expired token + success
    let resetAttempt = 0
    server.use(
      http.post('*/api/v1/users/forgot-password', () =>
        HttpResponse.json({
          message: 'If an account exists for that email, password reset instructions have been issued',
          devResetToken: 'dev-token-abc123',
        }),
      ),
      http.post('*/api/v1/users/reset-password', () => {
        resetAttempt += 1
        if (resetAttempt === 1) {
          return HttpResponse.json(
            {
              status: 410,
              code: 'INVALID_OR_EXPIRED_RESET_TOKEN',
              title: 'Gone',
              detail: 'Token expired',
            },
            { status: 410 },
          )
        }
        return HttpResponse.json({ message: 'Password has been reset successfully' })
      }),
    )

    const devView = renderAuthRoute('/forgot-password')
    fireEvent.change(await screen.findByLabelText(/Email/i), {
      target: { value: 'aarav@cinepulse.local' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Send Reset Link' }))

    expect(await screen.findByText(/Dev only — Simulated Reset Token/i)).toBeInTheDocument()
    expect(screen.queryByLabelText(/Reset Token/i)).not.toBeInTheDocument()

    fireEvent.change(screen.getByLabelText(/^New Password/i, { selector: 'input' }), {
      target: { value: 'NewPass99' },
    })
    fireEvent.change(screen.getByLabelText(/Confirm New Password/i, { selector: 'input' }), {
      target: { value: 'NewPass99' },
    })

    // First attempt -> 410 expired
    fireEvent.click(screen.getByRole('button', { name: 'Reset Password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid or expired reset link')

    // Second attempt -> 200 redirects to /login?reset=1
    fireEvent.click(screen.getByRole('button', { name: 'Reset Password' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-echo')).toHaveTextContent('/login?reset=1')
    })

    await act(async () => {
      const results = await axe.run(devView.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    devView.unmount()
  })
})
