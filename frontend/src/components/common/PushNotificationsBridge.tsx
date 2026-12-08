import { Capacitor } from '@capacitor/core'
import { PushNotifications } from '@capacitor/push-notifications'
import { useEffect, useRef } from 'react'
import { useNavigate } from 'react-router-dom'
import { registerPushToken } from '../../api/notifications'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'

/**
 * Registers the Android FCM token with CinePulse backend once authenticated on native mobile,
 * displays foreground push notifications as toasts, and navigates to the booking on tap.
 */
export function PushNotificationsBridge() {
  const { status } = useAuth()
  const isAuthenticated = status === 'authenticated'
  const { showToast } = useToast()
  const navigate = useNavigate()
  const registeredRef = useRef(false)

  useEffect(() => {
    if (!isAuthenticated || !Capacitor.isNativePlatform()) {
      registeredRef.current = false
      return
    }

    let cancelled = false
    const handles: Array<{ remove: () => Promise<void> }> = []

    const setup = async () => {
      try {
        let perm = await PushNotifications.checkPermissions()
        if (perm.receive === 'prompt') {
          perm = await PushNotifications.requestPermissions()
        }
        if (perm.receive !== 'granted' || cancelled) {
          return
        }

        const regHandle = await PushNotifications.addListener('registration', async (token) => {
          if (cancelled || registeredRef.current) return
          registeredRef.current = true
          try {
            await registerPushToken('ANDROID', token.value)
          } catch {
            registeredRef.current = false
          }
        })
        handles.push(regHandle)

        const fgHandle = await PushNotifications.addListener('pushNotificationReceived', (notification) => {
          showToast({
            title: notification.title ?? 'CinePulse Update',
            description: notification.body ?? undefined,
            variant: 'info',
          })
        })
        handles.push(fgHandle)

        const actionHandle = await PushNotifications.addListener('pushNotificationActionPerformed', (action) => {
          const bookingId = action.notification.data?.bookingId
          if (bookingId) {
            navigate(`/bookings/${bookingId}/confirmation`)
          }
        })
        handles.push(actionHandle)

        await PushNotifications.register()
      } catch {
        // Push setup is best-effort and must never block app usage
      }
    }

    void setup()

    return () => {
      cancelled = true
      for (const h of handles) {
        void h.remove()
      }
    }
  }, [isAuthenticated, navigate, showToast])

  return null
}

export default PushNotificationsBridge
