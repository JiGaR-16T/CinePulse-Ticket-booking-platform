import { type FormEvent, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { forgotPassword, resetPassword } from '../../api'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { PasswordInput } from '../../components/ui/PasswordInput'
import { validateEmail, validatePasswordPolicy } from '../../features/auth/authValidation'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import type { ApiError } from '../../types'

export function ForgotPasswordPage() {
  const location = useLocation()
  const navigate = useNavigate()
  const searchParams = new URLSearchParams(location.search)
  const initialToken = searchParams.get('token')?.trim() ?? ''

  const [step, setStep] = useState<'request' | 'reset'>(
    location.pathname === '/reset-password' || initialToken ? 'reset' : 'request',
  )
  const [email, setEmail] = useState('')
  const [token, setToken] = useState(initialToken)
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')

  const [requestNotice, setRequestNotice] = useState<string | null>(null)
  const [devResetToken, setDevResetToken] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const mergedErrors = {
    ...(serverError ? fieldErrors(serverError) : {}),
    ...clientErrors,
  }

  const handleRequestSubmit = async (e: FormEvent) => {
    e.preventDefault()
    const emailErr = validateEmail(email)
    if (emailErr) {
      setClientErrors({ email: emailErr })
      return
    }
    setClientErrors({})
    setServerError(null)
    setSubmitting(true)

    try {
      const res = await forgotPassword({ email: email.trim().toLowerCase() })
      setRequestNotice(res.message)
      setDevResetToken(res.devResetToken ?? null)
      if (res.devResetToken) {
        setToken(res.devResetToken)
        setStep('reset')
      }
    } catch (err) {
      setServerError(isApiError(err) ? err : normalizeApiError(err))
    } finally {
      setSubmitting(false)
    }
  }

  const handleResetSubmit = async (e: FormEvent) => {
    e.preventDefault()
    const nextErrors: Record<string, string> = {}
    if (!token.trim()) {
      setServerError({
        status: 410,
        code: 'INVALID_OR_EXPIRED_RESET_TOKEN',
        title: 'Gone',
        detail: 'Open the reset link from your email to reset your password.',
        errors: [],
      })
      return
    }
    const passErr = validatePasswordPolicy(newPassword)
    if (passErr) nextErrors.newPassword = passErr
    if (confirmPassword !== newPassword) {
      nextErrors.confirmPassword = 'Passwords do not match'
    }
    if (Object.keys(nextErrors).length > 0) {
      setClientErrors(nextErrors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)

    try {
      await resetPassword({ token: token.trim(), newPassword })
      navigate('/login?reset=1', { replace: true })
    } catch (err) {
      setServerError(isApiError(err) ? err : normalizeApiError(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Card className="p-6 sm:p-8">
      <div className="mb-5">
        <div className="flex items-center justify-between">
          <Badge variant="crimson">
            Step {step === 'request' ? '1 of 2' : '2 of 2'}
          </Badge>
          <Link to="/login" className="text-xs font-semibold text-crimson hover:underline">
            Back to Login
          </Link>
        </div>
        <h1 className="mt-3 text-2xl font-bold text-text-primary">
          {step === 'request' ? 'Forgot Password' : 'Reset Password'}
        </h1>
        <p className="mt-1 text-sm text-text-secondary">
          {step === 'request'
            ? "Enter your email address and we'll send you a 15-minute password reset link."
            : 'Choose a new password for your account.'}
        </p>
      </div>

      {requestNotice && (
        <div
          role="status"
          className="mb-4 rounded-lg border border-seat-available/30 bg-success-bg px-3 py-2 text-xs font-medium text-text-primary"
        >
          {requestNotice}
        </div>
      )}

      {devResetToken && (
        <div
          role="note"
          className="mb-4 rounded-lg border border-seat-filling-fast/40 bg-warning-bg px-3 py-2.5 text-xs"
        >
          <p className="font-bold text-warning">Dev only — Simulated Reset Token</p>
          <p className="mt-1 font-mono break-all text-text-primary">{devResetToken}</p>
          <Link
            to={`/reset-password?token=${encodeURIComponent(devResetToken)}`}
            onClick={() => {
              setToken(devResetToken)
              setStep('reset')
            }}
            className="mt-2 inline-block font-semibold text-crimson hover:underline"
          >
            Open reset link with this token ›
          </Link>
        </div>
      )}

      {serverError && (
        <div
          role="alert"
          className="mb-4 rounded-lg border border-danger/30 bg-danger-bg px-3 py-2 text-sm font-medium text-danger"
        >
          {serverError.status === 410 || serverError.code === 'INVALID_OR_EXPIRED_RESET_TOKEN'
            ? 'Invalid or expired reset link. Please request a new one.'
            : serverError.detail}
        </div>
      )}

      {step === 'request' ? (
        <form onSubmit={handleRequestSubmit} className="space-y-4" noValidate>
          <FormField label="Email" htmlFor="fp-email" required error={mergedErrors.email}>
            <Input
              id="fp-email"
              type="email"
              value={email}
              disabled={submitting}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="you@example.com"
            />
          </FormField>

          <Button type="submit" size="lg" loading={submitting} className="w-full">
            {submitting ? 'Sending...' : 'Send Reset Link'}
          </Button>
        </form>
      ) : !token.trim() ? (
        <div className="space-y-4">
          <p className="rounded-lg border border-border-default bg-bg-elevated px-3 py-3 text-sm text-text-secondary">
            Please open the password reset link sent to your email to choose a new password.
          </p>
          <Button
            type="button"
            size="lg"
            className="w-full"
            onClick={() => {
              setServerError(null)
              setClientErrors({})
              setStep('request')
            }}
          >
            Request a Reset Link
          </Button>
        </div>
      ) : (
        <form onSubmit={handleResetSubmit} className="space-y-4" noValidate>

          <FormField
            label="New Password"
            htmlFor="rp-new-password"
            required
            hint="8–72 chars with at least one letter and one digit"
            error={mergedErrors.newPassword}
          >
            <PasswordInput
              id="rp-new-password"
              autoComplete="new-password"
              value={newPassword}
              disabled={submitting}
              onChange={(e) => setNewPassword(e.target.value)}
              placeholder="New password"
            />
          </FormField>

          <FormField
            label="Confirm New Password"
            htmlFor="rp-confirm-password"
            required
            error={mergedErrors.confirmPassword}
          >
            <PasswordInput
              id="rp-confirm-password"
              autoComplete="new-password"
              value={confirmPassword}
              disabled={submitting}
              onChange={(e) => setConfirmPassword(e.target.value)}
              placeholder="Confirm new password"
            />
          </FormField>

          <Button type="submit" size="lg" loading={submitting} className="w-full">
            {submitting ? 'Processing...' : 'Reset Password'}
          </Button>

          <button
            type="button"
            onClick={() => {
              setServerError(null)
              setClientErrors({})
              setStep('request')
            }}
            className="block w-full text-center text-xs font-semibold text-text-secondary hover:text-crimson"
          >
            Request another reset link
          </button>
        </form>
      )}
    </Card>
  )
}

export default ForgotPasswordPage
