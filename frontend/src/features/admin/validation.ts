export function validateOptionalHttpUrl(raw: string): string | null {
  const trimmed = raw.trim()
  if (!trimmed) return null
  try {
    const parsed = new URL(trimmed)
    if (
      (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') ||
      !parsed.hostname
    ) {
      return 'URL must start with http:// or https:// and include a valid host'
    }
    return null
  } catch {
    return 'Enter a valid HTTP or HTTPS URL'
  }
}

export function validateIanaRegionTimezone(rawZone: string): string | null {
  const trimmed = rawZone.trim()
  if (!trimmed) {
    return 'Timezone is required'
  }
  if (
    !trimmed.includes('/') ||
    trimmed.startsWith('GMT') ||
    trimmed.startsWith('UTC') ||
    trimmed.startsWith('UT')
  ) {
    return 'Timezone must be a valid IANA region ID (e.g. Asia/Kolkata; offsets rejected)'
  }
  try {
    new Intl.DateTimeFormat('en-US', { timeZone: trimmed })
    return null
  } catch {
    return `Unknown IANA timezone: ${trimmed}`
  }
}
