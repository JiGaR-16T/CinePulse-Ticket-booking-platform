import { type FormEvent, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../app/auth-context'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Checkbox } from '../../components/ui/CheckboxRadioToggle'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { PasswordInput } from '../../components/ui/PasswordInput'
import {
  getPasswordStrength,
  normalizeWhatsappE164,
  validateEmail,
  validateName,
  validateOptionalPhone,
  validatePasswordPolicy,
  validateWhatsappNumber,
} from '../../features/auth/authValidation'
import { cn } from '../../lib/classNames'
import { fieldErrors, isApiError, normalizeApiError } from '../../lib/errors'
import { extractSafeNextTarget } from '../../lib/navigation'
import type { ApiError } from '../../types'

export function RegisterPage() {
  const { register } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()

  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [phone, setPhone] = useState('')
  const [waCountryCode, setWaCountryCode] = useState('+91')
  const [whatsappInput, setWhatsappInput] = useState('')
  const [whatsappOptIn, setWhatsappOptIn] = useState(false)
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [acceptedTerms, setAcceptedTerms] = useState(false)

  const [submitting, setSubmitting] = useState(false)
  const [serverError, setServerError] = useState<ApiError | null>(null)
  const [clientErrors, setClientErrors] = useState<Record<string, string>>({})

  const strength = getPasswordStrength(password)
  const mergedErrors = {
    ...(serverError ? fieldErrors(serverError) : {}),
    ...clientErrors,
  }

  if (serverError?.status === 409 && !mergedErrors.email) {
    mergedErrors.email = 'An account with this email already exists'
  }

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()

    const nextClientErrors: Record<string, string> = {}
    const nameErr = validateName(name)
    if (nameErr) nextClientErrors.name = nameErr
    const emailErr = validateEmail(email)
    if (emailErr) nextClientErrors.email = emailErr
    const phoneErr = validateOptionalPhone(phone)
    if (phoneErr) nextClientErrors.phone = phoneErr
    const normalizedWhatsapp = normalizeWhatsappE164(waCountryCode, whatsappInput)
    const waErr = validateWhatsappNumber(normalizedWhatsapp)
    if (waErr) nextClientErrors.whatsappNumber = waErr
    if (!whatsappOptIn) {
      nextClientErrors.whatsappOptIn = 'WhatsApp notification consent is required'
    }
    const passErr = validatePasswordPolicy(password)
    if (passErr) nextClientErrors.password = passErr
    if (confirmPassword !== password) {
      nextClientErrors.confirmPassword = 'Passwords do not match'
    }
    if (!acceptedTerms) {
      nextClientErrors.terms = 'You must agree to the terms to continue'
    }

    if (Object.keys(nextClientErrors).length > 0) {
      setClientErrors(nextClientErrors)
      return
    }

    setClientErrors({})
    setServerError(null)
    setSubmitting(true)

    try {
      await register({
        name: name.trim(),
        email: email.trim().toLowerCase(),
        phone: phone.trim() ? phone.trim() : null,
        password,
        whatsappNumber: normalizedWhatsapp,
        whatsappOptIn: true,
      })
      const safeNext = extractSafeNextTarget(location.search, location.state, '')
      const target = safeNext
        ? `/login?registered=1&next=${encodeURIComponent(safeNext)}`
        : '/login?registered=1'
      navigate(target, { replace: true })
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setServerError(apiErr)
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
        <h1 className="mt-3 text-2xl font-bold text-text-primary">Create an Account</h1>
        <p className="mt-1 text-sm text-text-secondary">
          Join CinePulse to reserve seats and manage your tickets
        </p>
      </div>

      {serverError && serverError.status !== 409 && serverError.errors.length === 0 && (
        <div
          role="alert"
          className="mb-4 rounded-lg border border-danger/30 bg-danger-bg px-3 py-2 text-sm font-medium text-danger"
        >
          {serverError.detail}
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-4" noValidate>
        <FormField label="Full Name" htmlFor="reg-name" required error={mergedErrors.name}>
          <Input
            id="reg-name"
            type="text"
            autoComplete="name"
            value={name}
            disabled={submitting}
            onChange={(e) => setName(e.target.value)}
            placeholder="Aarav Sharma"
          />
        </FormField>

        <FormField label="Email" htmlFor="reg-email" required error={mergedErrors.email}>
          <Input
            id="reg-email"
            type="email"
            autoComplete="email"
            value={email}
            disabled={submitting}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="you@example.com"
          />
        </FormField>

        <FormField
          label="WhatsApp Number (for ticket confirmation)"
          htmlFor="reg-whatsapp"
          required
          hint="E.g. 9876543210 or +919876543210"
          error={mergedErrors.whatsappNumber}
        >
          <div className="flex gap-2">
            <select
              aria-label="WhatsApp country code"
              value={waCountryCode}
              disabled={submitting}
              onChange={(e) => setWaCountryCode(e.target.value)}
              className="rounded-xl border border-border bg-bg-surface px-2.5 py-2 text-sm text-text-primary focus:border-accent-primary focus:outline-none"
            >
              <option value="+91">+91 (IN)</option>
              <option value="+1">+1 (US/CA)</option>
              <option value="+44">+44 (UK)</option>
              <option value="+971">+971 (UAE)</option>
              <option value="+65">+65 (SG)</option>
            </select>
            <Input
              id="reg-whatsapp-input"
              aria-label="WhatsApp Number"
              type="tel"
              autoComplete="tel"
              value={whatsappInput}
              disabled={submitting}
              onChange={(e) => setWhatsappInput(e.target.value)}
              placeholder="9876543210"
              className="flex-1"
            />
          </div>
        </FormField>

        <FormField
          label="Phone Number (optional)"
          htmlFor="reg-phone"
          hint="E.g. +919876543210"
          error={mergedErrors.phone}
        >
          <Input
            id="reg-phone"
            type="tel"
            autoComplete="tel"
            value={phone}
            disabled={submitting}
            onChange={(e) => setPhone(e.target.value)}
            placeholder="+919876543210"
          />
        </FormField>

        <div className="space-y-2">
          <FormField
            label="Password"
            htmlFor="reg-password"
            required
            hint="8–72 chars with at least one letter and one digit"
            error={mergedErrors.password}
          >
            <PasswordInput
              id="reg-password"
              autoComplete="new-password"
              value={password}
              disabled={submitting}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="Create a strong password"
            />
          </FormField>

          {password.length > 0 && (
            <div className="flex items-center gap-2 text-xs" aria-live="polite">
              <div className="flex flex-1 gap-1">
                {[1, 2, 3].map((step) => (
                  <span
                    key={step}
                    className={cn(
                      'h-1.5 flex-1 rounded-full',
                      step <= strength.score
                        ? strength.score === 3
                          ? 'bg-seat-available'
                          : strength.score === 2
                            ? 'bg-seat-filling-fast'
                            : 'bg-danger'
                        : 'bg-border',
                    )}
                  />
                ))}
              </div>
              <span className="font-semibold text-text-secondary">
                Strength: {strength.label}
              </span>
            </div>
          )}
        </div>

        <FormField
          label="Confirm Password"
          htmlFor="reg-confirm-password"
          required
          error={mergedErrors.confirmPassword}
        >
          <PasswordInput
            id="reg-confirm-password"
            autoComplete="new-password"
            value={confirmPassword}
            disabled={submitting}
            onChange={(e) => setConfirmPassword(e.target.value)}
            placeholder="Re-enter password"
          />
        </FormField>

        <div>
          <Checkbox
            id="reg-whatsapp-consent"
            checked={whatsappOptIn}
            disabled={submitting}
            onChange={(e) => setWhatsappOptIn(e.target.checked)}
            label="I consent to receive booking confirmations and ticket updates on WhatsApp"
          />
          {mergedErrors.whatsappOptIn && (
            <p role="alert" className="mt-1 text-xs font-medium text-danger">
              {mergedErrors.whatsappOptIn}
            </p>
          )}
        </div>

        <div>
          <Checkbox
            id="reg-terms"
            checked={acceptedTerms}
            disabled={submitting}
            onChange={(e) => setAcceptedTerms(e.target.checked)}
            label="I understand CinePulse is a college project demo with simulated payments"
          />
          {mergedErrors.terms && (
            <p role="alert" className="mt-1 text-xs font-medium text-danger">
              {mergedErrors.terms}
            </p>
          )}
        </div>

        <Button type="submit" size="lg" loading={submitting} className="w-full">
          {submitting ? 'Creating account...' : 'Create Account'}
        </Button>
      </form>

      <p className="mt-6 text-center text-sm text-text-secondary">
        Already have an account?{' '}
        <Link to="/login" className="font-semibold text-crimson hover:underline">
          Sign In
        </Link>
      </p>
    </Card>
  )
}

export default RegisterPage
