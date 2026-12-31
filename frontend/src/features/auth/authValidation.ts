const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PHONE_REGEX = /^\+?[1-9]\d{6,14}$/
const E164_REGEX = /^\+[1-9]\d{6,14}$/
const HAS_LETTER = /[A-Za-z]/
const HAS_DIGIT = /\d/

export function validateEmail(email: string): string | null {
  const clean = email.trim()
  if (!clean) return 'Email is required'
  if (clean.length > 255) return 'Email must not exceed 255 characters'
  if (!EMAIL_REGEX.test(clean)) return 'Invalid email format'
  return null
}

export function validateName(name: string): string | null {
  const clean = name.trim()
  if (!clean) return 'Name is required'
  if (clean.length < 2 || clean.length > 120) {
    return 'Name must be between 2 and 120 characters'
  }
  return null
}

export function validateOptionalPhone(phone: string): string | null {
  const clean = phone.trim()
  if (!clean) return null
  if (clean.length > 20 || !PHONE_REGEX.test(clean)) {
    return 'Phone must be a valid number (7–15 digits, optional leading +)'
  }
  return null
}

export function normalizeWhatsappE164(countryCode: string, rawNumber: string): string {
  const trimmed = rawNumber.trim().replace(/[\s()-]/g, '')
  if (!trimmed) return ''
  if (trimmed.startsWith('+')) return trimmed
  const digits = trimmed.replace(/^0+/, '')
  return `${countryCode}${digits}`
}

export function validateWhatsappNumber(e164: string): string | null {
  if (!e164) return 'WhatsApp number is required for booking confirmations'
  if (!E164_REGEX.test(e164)) {
    return 'Enter a valid WhatsApp number with country code (e.g. +919876543210)'
  }
  return null
}

export function validatePasswordPolicy(password: string): string | null {
  if (!password) return 'Password is required'
  const byteLength = new TextEncoder().encode(password).length
  if (password.length < 8) return 'Password must be at least 8 characters'
  if (byteLength > 72) return 'Password must not exceed 72 bytes'
  if (!HAS_LETTER.test(password) || !HAS_DIGIT.test(password)) {
    return 'Password must contain at least one letter and one digit'
  }
  return null
}

export function getPasswordStrength(password: string): {
  label: 'Weak' | 'Fair' | 'Strong'
  score: 1 | 2 | 3
} {
  if (!password || password.length < 8) {
    return { label: 'Weak', score: 1 }
  }
  const hasUpper = /[A-Z]/.test(password)
  const hasLower = /[a-z]/.test(password)
  const hasDigit = HAS_DIGIT.test(password)
  const hasSymbol = /[^A-Za-z0-9]/.test(password)
  if (password.length >= 10 && hasUpper && hasLower && hasDigit && hasSymbol) {
    return { label: 'Strong', score: 3 }
  }
  if (HAS_LETTER.test(password) && hasDigit) {
    return { label: 'Fair', score: 2 }
  }
  return { label: 'Weak', score: 1 }
}
