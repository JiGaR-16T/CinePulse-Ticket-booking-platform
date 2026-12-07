import { type FormEvent, useEffect, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../app/auth-context'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { PasswordInput } from '../../components/ui/PasswordInput'
import { validateEmail } from '../../features/auth/authValidation'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import { extractSafeNextTarget } from '../../lib/navigation'
import type { ApiError } from '../../types'

export function LoginPage() {
  const { login } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()

  const isAdminLogin = location.pathname.startsWith('/admin')
  const searchParams = new URLSearchParams(location.search)
  const registeredFlag = searchParams.get('registered') === '1'
  const resetFlag = searchParams.get('reset') === '1'

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientFieldErrors, setClientFieldErrors] = useState<Record<string, string>>({})
  const [rateLimitCountdown, setRateLimitCountdown] = useState(0)

  useEffect(() => {
    if (rateLimitCountdown <= 0) return
    const timer = window.setInterval(() => {
      setRateLimitCountdown((prev) => (prev <= 1 ? 0 : prev - 1))
    }, 1000)
    return () => window.clearInterval(timer)
  }, [rateLimitCountdown])

  const mergedFieldErrors = {
    ...(serverError ? fieldErrors(serverError) : {}),
    ...clientFieldErrors,
  }

  const resolvedErrorBanner = (() => {
    if (!serverError) return null
    if (serverError.status === 401) return 'Invalid email or password'
    if (serverError.status === 403) return 'Account is deactivated'
    if (serverError.status === 429) {
      return rateLimitCountdown > 0
        ? `Too many login attempts. Try again shortly (${rateLimitCountdown}s)`
        : 'Too many login attempts. Try again shortly'
    }
    return serverError.detail
  })()

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (rateLimitCountdown > 0) return

    const emailErr = validateEmail(email)
    const passwordErr = password.length === 0 ? 'Password is required' : null
    if (emailErr || passwordErr) {
      setClientFieldErrors({
        ...(emailErr ? { email: emailErr } : {}),
        ...(passwordErr ? { password: passwordErr } : {}),
      })
      return
    }

    setClientFieldErrors({})
    setServerError(null)
    setSubmitting(true)

    try {
      const res = await login({
        email: email.trim().toLowerCase(),
        password,
      })
      const safeNext = extractSafeNextTarget(location.search, location.state, '')
      if (safeNext) {
        navigate(safeNext, { replace: true })
      } else if (res.user.role === 'ADMIN') {
        navigate('/admin/dashboard', { replace: true })
      } else {
        navigate('/', { replace: true })
      }
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(apiErr)
      if (apiErr.status === 429) {
        setRateLimitCountdown(apiErr.retryAfterSeconds ?? 60)
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Card className="p-6 sm:p-8">
      <div className="mb-6 text-center">
        <span className="inline-flex h-10 w-10 items-center justify-center rounded-xl bg-crimson text-lg font-extrabold text-text-inverse">
          CP
        </span>
        <h1 className="mt-3 text-2xl font-bold text-text-primary">
          {isAdminLogin ? 'Admin Sign In' : 'Sign In to CinePulse'}
        </h1>
        <p className="mt-1 text-sm text-text-secondary">
          {isAdminLogin
            ? 'Authorized administrators only'
            : 'Book tickets and manage your bookings'}
        </p>
      </div>

      {registeredFlag && (
        <p
          role="status"
          className="mb-4 rounded-lg border border-seat-available/30 bg-success-bg px-3 py-2 text-xs font-semibold text-success"
        >
          Account created! Please sign in.
        </p>
      )}

      {resetFlag && (
        <p
          role="status"
          className="mb-4 rounded-lg border border-seat-available/30 bg-success-bg px-3 py-2 text-xs font-semibold text-success"
        >
          Password updated! Please sign in with your new password.
        </p>
      )}

      {resolvedErrorBanner && (
        <div
          role="alert"
          className="mb-4 rounded-lg border border-danger/30 bg-danger-bg px-3 py-2.5 text-sm font-medium text-danger"
        >
          {resolvedErrorBanner}
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-4" noValidate>
        <FormField label="Email" htmlFor="login-email" required error={mergedFieldErrors.email}>
          <Input
            id="login-email"
            type="email"
            autoComplete="email"
            value={email}
            disabled={submitting}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="you@example.com"
          />
        </FormField>

        <FormField
          label="Password"
          htmlFor="login-password"
          required
          error={mergedFieldErrors.password}
        >
          <PasswordInput
            id="login-password"
            autoComplete="current-password"
            value={password}
            disabled={submitting}
            onChange={(e) => setPassword(e.target.value)}
            placeholder="Enter your password"
          />
        </FormField>

        <div className="flex justify-end">
          <Link
            to="/forgot-password"
            className="text-xs font-semibold text-crimson hover:underline"
          >
            Forgot password?
          </Link>
        </div>

        <Button
          type="submit"
          size="lg"
          loading={submitting}
          disabled={rateLimitCountdown > 0}
          className="w-full"
        >
          {submitting ? 'Signing in...' : 'Sign In'}
        </Button>
      </form>

      {!isAdminLogin && (
        <p className="mt-6 text-center text-sm text-text-secondary">
          New to CinePulse?{' '}
          <Link to="/register" className="font-semibold text-crimson hover:underline">
            Create an account
          </Link>
        </p>
      )}
    </Card>
  )
}

export default LoginPage
