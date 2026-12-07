/**
 * Generates an RFC 4122 UUID v4 string without external dependencies.
 */
export function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    crypto.getRandomValues(bytes)
  } else {
    for (let i = 0; i < bytes.length; i += 1) {
      bytes[i] = Math.floor(Math.random() * 256)
    }
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0'))
  return `${hex.slice(0, 4).join('')}-${hex.slice(4, 6).join('')}-${hex.slice(6, 8).join('')}-${hex.slice(8, 10).join('')}-${hex.slice(10, 16).join('')}`
}

const activeIntentKeys = new Map<string, string>()

/**
 * Returns the active in-memory idempotency key for an action intent, creating one on first tap.
 * Reusing the same key across retries/double-taps ensures safe backend deduplication;
 * keys stay strictly in JS memory and are never persisted to Web Storage.
 */
export function getOrCreateActionIdempotencyKey(intentId: string): string {
  const existing = activeIntentKeys.get(intentId)
  if (existing) {
    return existing
  }
  const fresh = createIdempotencyKey()
  activeIntentKeys.set(intentId, fresh)
  return fresh
}

export function clearActionIdempotencyKey(intentId: string): void {
  activeIntentKeys.delete(intentId)
}

export function clearAllActionIdempotencyKeys(): void {
  activeIntentKeys.clear()
}
