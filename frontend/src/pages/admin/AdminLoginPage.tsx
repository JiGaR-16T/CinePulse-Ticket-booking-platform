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

export function AdminLoginPage() {
  const { status, user, login, logout } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()

  const rawSafeNext = extractSafeNextTarget(location.search, location.state, '/admin/dashboard')
  const safeNext = rawSafeNext.startsWith('/admin') ? rawSafeNext : '/admin/dashboard'

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [nonAdminRejected, setNonAdminRejected] = useState(false)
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

  useEffect(() => {
    if (status === 'authenticated' && user?.role === 'ADMIN') {
      navigate(safeNext, { replace: true })
    }
  }, [navigate, safeNext, status, user])

  const mergedFieldErrors = {
    ...(serverError ? fieldErrors(serverError) : {}),
    ...clientFieldErrors,
  }

  const resolvedErrorBanner = (() => {
    if (nonAdminRejected) {
      return 'This account does not have administrator access'
    }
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
    setNonAdminRejected(false)
    setSubmitting(true)

    try {
      const res = await login({
        email: email.trim().toLowerCase(),
        password,
      })
      if (res.user.role !== 'ADMIN') {
        await logout(false, { redirectTo: null })
        setNonAdminRejected(true)
        return
      }
      navigate(safeNext, { replace: true })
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
        <span className="inline-flex h-10 w-10 items-center justify-center rounded-xl bg-slate-header text-lg font-extrabold text-text-inverse">
          CP
        </span>
        <h1 className="mt-3 text-2xl font-bold text-text-primary">Admin Login</h1>
        <p className="mt-1 text-sm text-text-secondary">
          Sign in with an administrator account to access the CinePulse console
        </p>
      </div>

      {status === 'authenticated' && user && user.role !== 'ADMIN' && !nonAdminRejected && (
        <div
          role="alert"
          className="mb-4 space-y-2 rounded-lg border border-warning/30 bg-warning-bg px-3 py-2 text-xs text-warning"
        >
          <p className="font-semibold">
            Signed in as {user.email} ({user.role}), which does not have administrator access.
          </p>
          <Button
            size="sm"
            variant="secondary"
            onClick={() => void logout(false, { redirectTo: null })}
          >
            Sign Out Customer Session
          </Button>
        </div>
      )}

      {resolvedErrorBanner && (
        <div
          role="alert"
          className="mb-4 rounded-lg border border-danger/30 bg-danger-bg px-3 py-2 text-xs font-semibold text-danger"
        >
          {resolvedErrorBanner}
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-4" noValidate>
        <FormField label="Admin Email" htmlFor="admin-login-email" required error={mergedFieldErrors.email}>
          <Input
            id="admin-login-email"
            type="email"
            autoComplete="email"
            placeholder="admin@cinepulse.local"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            invalid={Boolean(mergedFieldErrors.email)}
          />
        </FormField>

        <FormField label="Password" htmlFor="admin-login-password" required error={mergedFieldErrors.password}>
          <PasswordInput
            id="admin-login-password"
            autoComplete="current-password"
            placeholder="Enter password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            invalid={Boolean(mergedFieldErrors.password)}
          />
        </FormField>

        <Button
          type="submit"
          variant="primary"
          className="w-full"
          loading={submitting}
          disabled={rateLimitCountdown > 0}
        >
          Sign In to Admin Panel
        </Button>
      </form>

      <div className="mt-5 flex items-center justify-between text-xs text-text-secondary">
        <Link to="/login" className="font-semibold text-crimson hover:underline">
          Customer Login
        </Link>
        <Link to="/" className="hover:underline">
          Return to CinePulse
        </Link>
      </div>
    </Card>
  )
}

export default AdminLoginPage
