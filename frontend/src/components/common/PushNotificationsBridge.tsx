import { Capacitor } from '@capacitor/core'
import { PushNotifications } from '@capacitor/push-notifications'
import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { registerPushToken } from '../../api/notifications'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import {
  getOrCreateDeviceIdentifier,
  isPushOptedOut,
  isPushPromptDismissed,
  isNativePushConfigured,
  isWebPushConfigured,
  isWebPushSupported,
  registerWebPushDevice,
  setPushPromptDismissed,
  setStoredFcmToken,
  subscribeWebForegroundMessages,
} from '../../lib/pushNotifications'
import { Button } from '../ui/Button'

function resolveTargetRoute(data?: Record<string, unknown>): string | null {
  if (!data) return null
  const rawRoute = typeof data.route === 'string' ? data.route.trim() : ''
  if (rawRoute.startsWith('/')) {
    return rawRoute
  }
  const bookingId =
    data.bookingId !== undefined && data.bookingId !== null
      ? String(data.bookingId).trim()
      : ''
  if (bookingId) {
    return `/bookings/${bookingId}/confirmation`
  }
  return null
}

/**
 * Unified Android + Web FCM bridge:
 * - Creates Android notification channel, registers/refreshes tokens, handles foreground & tap navigation
 * - Handles Web Push registration (with non-intrusive user-gesture pre-prompt), foreground messages,
 *   and service-worker click navigation (including post-login redirect if tapped while logged out).
 */
export function PushNotificationsBridge() {
  const { status } = useAuth()
  const isAuthenticated = status === 'authenticated'
  const { showToast } = useToast()
  const navigate = useNavigate()
  const [showPrePrompt, setShowPrePrompt] = useState(false)
  const pendingRouteRef = useRef<string | null>(null)

  const navigateSafely = useCallback(
    (route: string) => {
      if (status === 'authenticated') {
        navigate(route)
      } else {
        pendingRouteRef.current = route
        navigate(`/login?next=${encodeURIComponent(route)}`)
      }
    },
    [navigate, status],
  )

  useEffect(() => {
    if (isAuthenticated && pendingRouteRef.current) {
      const route = pendingRouteRef.current
      pendingRouteRef.current = null
      navigate(route)
    }
  }, [isAuthenticated, navigate])

  // Service worker click -> navigate existing tab
  useEffect(() => {
    if (Capacitor.isNativePlatform() || !('serviceWorker' in navigator)) {
      return
    }
    const onSwMessage = (event: MessageEvent) => {
      const payload = event.data as { type?: string; route?: string; bookingId?: string } | undefined
      if (payload?.type !== 'CINEPULSE_PUSH_NAVIGATE') return
      const target =
        payload.route ||
        (payload.bookingId ? `/bookings/${payload.bookingId}/confirmation` : '/bookings')
      navigateSafely(target)
    }
    navigator.serviceWorker.addEventListener('message', onSwMessage)
    return () => navigator.serviceWorker.removeEventListener('message', onSwMessage)
  }, [navigateSafely])

  // Android native push lifecycle
  useEffect(() => {
    if (!Capacitor.isNativePlatform()) {
      return
    }
    let cancelled = false
    const handles: Array<{ remove: () => Promise<void> }> = []

    const setupNative = async () => {
      try {
        await PushNotifications.createChannel({
          id: 'cinepulse_bookings',
          name: 'Booking Confirmations',
          description: 'Instant ticket confirmations and showtime alerts',
          importance: 4,
          visibility: 1,
        }).catch(() => undefined)

        const actionHandle = await PushNotifications.addListener(
          'pushNotificationActionPerformed',
          (action) => {
            const target = resolveTargetRoute(action.notification.data as Record<string, unknown>)
            if (target) {
              navigateSafely(target)
            }
          },
        )
        handles.push(actionHandle)

        const fgHandle = await PushNotifications.addListener(
          'pushNotificationReceived',
          (notification) => {
            showToast({
              title: notification.title ?? 'CinePulse Update',
              description: notification.body ?? undefined,
              variant: 'info',
            })
          },
        )
        handles.push(fgHandle)

        if (!isAuthenticated || isPushOptedOut() || !isNativePushConfigured()) {
          return
        }

        const regHandle = await PushNotifications.addListener('registration', async (token) => {
          if (cancelled) return
          try {
            const deviceIdentifier = getOrCreateDeviceIdentifier()
            await registerPushToken('ANDROID', token.value, deviceIdentifier)
            setStoredFcmToken(token.value)
          } catch {
            // Best-effort token registration; never block app
          }
        })
        handles.push(regHandle)

        const perm = await PushNotifications.checkPermissions()
        if (perm.receive === 'granted') {
          await PushNotifications.register()
        } else if (perm.receive === 'prompt' && !isPushPromptDismissed() && !cancelled) {
          setShowPrePrompt(true)
        }
      } catch {
        // Push setup is best-effort
      }
    }

    void setupNative()
    return () => {
      cancelled = true
      for (const h of handles) {
        void h.remove()
      }
    }
  }, [isAuthenticated, navigateSafely, showToast])

  // Web push lifecycle (only when configured and supported)
  useEffect(() => {
    if (Capacitor.isNativePlatform() || !isAuthenticated || isPushOptedOut()) {
      return
    }
    if (!isWebPushConfigured()) {
      return
    }

    let cancelled = false
    let unsubscribeFg: (() => void) | null = null

    const setupWeb = async () => {
      const supported = await isWebPushSupported()
      if (!supported || cancelled) return

      if (Notification.permission === 'granted') {
        await registerWebPushDevice(false)
        unsubscribeFg = subscribeWebForegroundMessages((msg) => {
          showToast({
            title: msg.title,
            description: msg.body,
            variant: 'info',
          })
        })
      } else if (Notification.permission === 'default' && !isPushPromptDismissed()) {
        setShowPrePrompt(true)
      }
    }

    void setupWeb()
    return () => {
      cancelled = true
      unsubscribeFg?.()
    }
  }, [isAuthenticated, showToast])

  const handleEnableFromPrePrompt = async () => {
    setShowPrePrompt(false)
    setPushPromptDismissed(true)
    if (Capacitor.isNativePlatform()) {
      if (!isNativePushConfigured()) {
        return
      }
      try {
        const perm = await PushNotifications.requestPermissions()
        if (perm.receive === 'granted') {
          await PushNotifications.register()
          showToast({ title: 'Push notifications enabled', variant: 'success' })
        }
      } catch {
        // ignore
      }
      return
    }

    const result = await registerWebPushDevice(true)
    if (result.status === 'registered') {
      showToast({ title: 'Browser push notifications enabled', variant: 'success' })
    } else if (result.status === 'denied') {
      showToast({
        title: 'Notifications blocked in browser',
        description: 'You can re-enable them anytime in browser site settings or your Profile.',
        variant: 'info',
      })
    }
  }

  const handleDismissPrePrompt = () => {
    setShowPrePrompt(false)
    setPushPromptDismissed(true)
  }

  if (!showPrePrompt || !isAuthenticated) {
    return null
  }

  return (
    <div
      role="region"
      aria-label="Enable booking push notifications"
      className="fixed bottom-4 right-4 z-50 max-w-sm rounded-2xl border border-border-default bg-bg-surface p-4 shadow-xl"
    >
      <p className="text-sm font-bold text-text-primary">
        Get instant ticket confirmations
      </p>
      <p className="mt-1 text-xs text-text-secondary">
        Enable push notifications to receive your booking confirmation and quick ticket access on this device.
      </p>
      <div className="mt-3 flex items-center justify-end gap-2">
        <Button size="sm" variant="ghost" onClick={handleDismissPrePrompt}>
          Not now
        </Button>
        <Button size="sm" variant="primary" onClick={() => void handleEnableFromPrePrompt()}>
          Enable Notifications
        </Button>
      </div>
    </div>
  )
}

export default PushNotificationsBridge
