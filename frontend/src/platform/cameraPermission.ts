import { isNative } from './platform'

export interface ScannerCameraCheckResult {
  allowed: boolean
  state: 'granted' | 'prompt' | 'denied' | 'unsupported'
  message?: string
}

/**
 * Checks camera permission status when the Admin scanner is explicitly started (never on app boot).
 * On Android Capacitor WebView, BridgeWebChromeClient handles the OS runtime Manifest.permission.CAMERA
 * prompt when navigator.mediaDevices.getUserMedia is invoked.
 */
export async function prepareScannerCameraAccess(
  nativeOverride?: boolean,
): Promise<ScannerCameraCheckResult> {
  const native = nativeOverride ?? isNative()

  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
    return {
      allowed: false,
      state: 'unsupported',
      message:
        'Camera API is unavailable on this device/WebView. Use the manual QR paste or USB keyboard-wedge input.',
    }
  }

  try {
    if (navigator.permissions && typeof navigator.permissions.query === 'function') {
      const status = await navigator.permissions.query({
        name: 'camera' as PermissionName,
      })
      if (status.state === 'denied') {
        return {
          allowed: false,
          state: 'denied',
          message: native
            ? 'Camera permission is denied for CinePulse. Open Android Settings -> Apps -> CinePulse -> Permissions -> Camera and allow access, then tap Retry Camera.'
            : 'Camera permission is blocked in browser settings. Allow Camera access for this site and tap Retry Camera.',
        }
      }
      return {
        allowed: true,
        state: status.state === 'granted' ? 'granted' : 'prompt',
      }
    }
  } catch {
    // Some WebViews do not support Permissions API query('camera'); let getUserMedia trigger prompt cleanly.
  }

  return { allowed: true, state: 'prompt' }
}
