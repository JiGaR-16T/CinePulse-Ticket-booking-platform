import type { PermissionStatus, Position, PositionOptions } from '@capacitor/geolocation'
import { isNative } from './platform'

export interface Coordinates {
  latitude: number
  longitude: number
}

export type GeolocationFailureReason =
  | 'permission_denied'
  | 'location_disabled'
  | 'timeout'
  | 'unavailable'

export type GeolocationResult =
  | { ok: true; coords: Coordinates }
  | { ok: false; reason: GeolocationFailureReason; message: string }

export interface CapacitorGeolocationLike {
  checkPermissions(): Promise<Pick<PermissionStatus, 'location' | 'coarseLocation'>>
  requestPermissions(options?: {
    permissions: Array<'location' | 'coarseLocation'>
  }): Promise<Pick<PermissionStatus, 'location' | 'coarseLocation'>>
  getCurrentPosition(
    options?: PositionOptions,
  ): Promise<{ coords: Pick<Position['coords'], 'latitude' | 'longitude'> }>
}

export interface DetectLocationOptions {
  nativeOverride?: boolean
  geolocationPlugin?: CapacitorGeolocationLike
  timeoutMs?: number
}

const DEFAULT_TIMEOUT_MS = 10000
const DEFAULT_MAX_AGE_MS = 60000

const FRIENDLY_MESSAGES: Record<GeolocationFailureReason, string> = {
  permission_denied:
    'Location permission was denied. Allow Location access in App Settings to auto-detect, or search for your city below.',
  location_disabled:
    'Location services are turned off on your device. Turn on Location (GPS) and try again, or search for your city below.',
  timeout:
    'Location detection timed out while waiting for a GPS fix. Try again or search for your city below.',
  unavailable:
    'Location detection is unavailable on this device. Please search for or select your city below.',
}

function hasLocationGrant(status: Pick<PermissionStatus, 'location' | 'coarseLocation'>): boolean {
  return status.location === 'granted' || status.coarseLocation === 'granted'
}

function extractErrorDetails(err: unknown): { code: string; message: string } {
  if (!err || typeof err !== 'object') {
    return { code: '', message: typeof err === 'string' ? err : '' }
  }
  const obj = err as { code?: unknown; message?: unknown }
  const code =
    typeof obj.code === 'string' || typeof obj.code === 'number' ? String(obj.code) : ''
  const message = typeof obj.message === 'string' ? obj.message : ''
  return { code, message }
}

function classifyNativeGeolocationError(err: unknown): GeolocationFailureReason {
  const { code, message } = extractErrorDetails(err)
  const combined = `${code} ${message}`

  if (/OS-PLUG-GLOC-0003|\bPERMISSION_DENIED\b|denied|permission/i.test(combined)) {
    return 'permission_denied'
  }
  if (
    /OS-PLUG-GLOC-0007|OS-PLUG-GLOC-0008|disabled|location services|not enabled|turn on|provider|unavailable/i.test(
      combined,
    )
  ) {
    return 'location_disabled'
  }
  if (/OS-PLUG-GLOC-0010|timeout|timed out/i.test(combined)) {
    return 'timeout'
  }
  return 'unavailable'
}

async function resolveDefaultCapacitorGeolocation(): Promise<CapacitorGeolocationLike> {
  const mod = await import('@capacitor/geolocation')
  const plugin = mod.Geolocation
  return {
    checkPermissions: () => plugin.checkPermissions(),
    requestPermissions: (options) => plugin.requestPermissions(options),
    getCurrentPosition: (options) => plugin.getCurrentPosition(options),
  }
}

async function detectViaCapacitor(
  plugin: CapacitorGeolocationLike,
  timeoutMs: number,
): Promise<GeolocationResult> {
  try {
    let status = await plugin.checkPermissions()
    if (!hasLocationGrant(status)) {
      status = await plugin.requestPermissions({
        permissions: ['location', 'coarseLocation'],
      })
    }

    if (!hasLocationGrant(status)) {
      return {
        ok: false,
        reason: 'permission_denied',
        message: FRIENDLY_MESSAGES.permission_denied,
      }
    }

    const position = await plugin.getCurrentPosition({
      enableHighAccuracy: false,
      timeout: timeoutMs,
      maximumAge: DEFAULT_MAX_AGE_MS,
      enableLocationFallback: true,
    })

    const { latitude, longitude } = position.coords
    if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
      return {
        ok: false,
        reason: 'unavailable',
        message: FRIENDLY_MESSAGES.unavailable,
      }
    }

    return { ok: true, coords: { latitude, longitude } }
  } catch (err: unknown) {
    const reason = classifyNativeGeolocationError(err)
    return {
      ok: false,
      reason,
      message: FRIENDLY_MESSAGES[reason],
    }
  }
}

function detectViaBrowser(timeoutMs: number): Promise<GeolocationResult> {
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    return Promise.resolve({
      ok: false,
      reason: 'unavailable',
      message: FRIENDLY_MESSAGES.unavailable,
    })
  }

  return new Promise((resolve) => {
    navigator.geolocation.getCurrentPosition(
      (position) => {
        resolve({
          ok: true,
          coords: {
            latitude: position.coords.latitude,
            longitude: position.coords.longitude,
          },
        })
      },
      (err) => {
        const reason: GeolocationFailureReason =
          err.code === 1
            ? 'permission_denied'
            : err.code === 2
              ? 'location_disabled'
              : err.code === 3
                ? 'timeout'
                : 'unavailable'
        resolve({
          ok: false,
          reason,
          message: FRIENDLY_MESSAGES[reason],
        })
      },
      {
        enableHighAccuracy: false,
        timeout: timeoutMs,
        maximumAge: DEFAULT_MAX_AGE_MS,
      },
    )
  })
}

export async function detectCurrentCoordinates(
  options: DetectLocationOptions = {},
): Promise<GeolocationResult> {
  const native = options.nativeOverride ?? isNative()
  const timeoutMs = options.timeoutMs ?? DEFAULT_TIMEOUT_MS

  if (native) {
    const plugin = options.geolocationPlugin ?? (await resolveDefaultCapacitorGeolocation())
    return detectViaCapacitor(plugin, timeoutMs)
  }

  return detectViaBrowser(timeoutMs)
}
