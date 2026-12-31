import { Capacitor } from '@capacitor/core'
import { PushNotifications } from '@capacitor/push-notifications'
import { useCallback, useEffect, useState } from 'react'
import {
  deletePushToken,
  listMyPushDevices,
  registerPushToken,
  sendTestPushNotification,
  type PushDeviceDto,
} from '../../api/notifications'
import { useToast } from '../../app/toast-context'
import { formatUtcInstant } from '../../lib/date'
import {
  disableThisDevicePush,
  getOrCreateDeviceIdentifier,
  isNativePushConfigured,
  isPushOptedOut,
  isWebPushConfigured,
  isWebPushSupported,
  registerWebPushDevice,
  setPushOptedOut,
  setStoredFcmToken,
} from '../../lib/pushNotifications'
import { Badge } from '../ui/Badge'
import { Button } from '../ui/Button'
import { Card } from '../ui/Card'

export function PushNotificationSettingsCard() {
  const { showToast } = useToast()
  const isNative = Capacitor.isNativePlatform()
  const [devices, setDevices] = useState<PushDeviceDto[]>([])
  const [loadingDevices, setLoadingDevices] = useState(true)
  const [supported, setSupported] = useState(true)
  const [permissionState, setPermissionState] = useState<'granted' | 'denied' | 'prompt' | 'unsupported'>('prompt')
  const [busy, setBusy] = useState(false)
  const [testing, setTesting] = useState(false)

  const refreshState = useCallback(async () => {
    try {
      const list = await listMyPushDevices()
      setDevices(list)
    } catch {
      // ignore if unavailable
    } finally {
      setLoadingDevices(false)
    }

    if (isNative) {
      setSupported(true)
      try {
        const perm = await PushNotifications.checkPermissions()
        setPermissionState(
          perm.receive === 'granted'
            ? 'granted'
            : perm.receive === 'denied'
              ? 'denied'
              : 'prompt',
        )
      } catch {
        setPermissionState('prompt')
      }
    } else {
      const ok = await isWebPushSupported()
      setSupported(ok)
      if (!ok) {
        setPermissionState('unsupported')
      } else {
        const p = Notification.permission
        setPermissionState(p === 'granted' ? 'granted' : p === 'denied' ? 'denied' : 'prompt')
      }
    }
  }, [isNative])

  useEffect(() => {
    let cancelled = false
    const timer = window.setTimeout(() => {
      if (!cancelled) {
        void refreshState()
      }
    }, 0)
    return () => {
      cancelled = true
      window.clearTimeout(timer)
    }
  }, [refreshState])

  const currentDeviceId = getOrCreateDeviceIdentifier()
  const thisDeviceRegistered = devices.some((d) => d.deviceIdentifier === currentDeviceId && d.active)
  const webConfigured = isNative ? isNativePushConfigured() : isWebPushConfigured()

  const handleEnableThisDevice = async () => {
    setBusy(true)
    setPushOptedOut(false)
    try {
      if (isNative) {
        if (!isNativePushConfigured()) {
          showToast({
            title: 'Android push not configured',
            description: 'Add google-services.json and rebuild to enable native push alerts.',
            variant: 'info',
          })
          return
        }
        let perm = await PushNotifications.checkPermissions()
        if (perm.receive !== 'granted') {
          perm = await PushNotifications.requestPermissions()
        }
        if (perm.receive !== 'granted') {
          setPermissionState('denied')
          showToast({
            title: 'Permission denied',
            description: 'Enable notifications for CinePulse in Android App Settings.',
            variant: 'info',
          })
          return
        }
        const handle = await PushNotifications.addListener('registration', async (token) => {
          try {
            await registerPushToken('ANDROID', token.value, currentDeviceId)
            setStoredFcmToken(token.value)
            await refreshState()
          } finally {
            void handle.remove()
          }
        })
        await PushNotifications.register()
        setPermissionState('granted')
        showToast({ title: 'Push notifications enabled on Android', variant: 'success' })
        return
      }

      const res = await registerWebPushDevice(true)
      if (res.status === 'registered') {
        setPermissionState('granted')
        showToast({ title: 'Push notifications enabled on this browser', variant: 'success' })
        await refreshState()
      } else if (res.status === 'denied') {
        setPermissionState('denied')
        showToast({
          title: 'Notifications blocked by browser',
          description: 'Allow notifications in browser site settings to receive alerts here.',
          variant: 'info',
        })
      } else if (res.status === 'unconfigured') {
        showToast({
          title: 'Web push not configured',
          description: 'VITE_FIREBASE_* and VAPID keys are required for browser push.',
          variant: 'info',
        })
      } else {
        showToast({ title: 'Unable to register browser push token', variant: 'danger' })
      }
    } finally {
      setBusy(false)
    }
  }

  const handleDisableThisDevice = async () => {
    setBusy(true)
    try {
      await disableThisDevicePush()
      showToast({ title: 'Push notifications disabled on this device', variant: 'success' })
      await refreshState()
    } finally {
      setBusy(false)
    }
  }

  const handleRemoveDevice = async (device: PushDeviceDto) => {
    setBusy(true)
    try {
      await deletePushToken(undefined, device.deviceIdentifier ?? undefined)
      setDevices((prev) => prev.filter((d) => d.id !== device.id))
      showToast({ title: 'Device removed', variant: 'success' })
    } finally {
      setBusy(false)
    }
  }

  const handleSendTest = async () => {
    setTesting(true)
    try {
      const res = await sendTestPushNotification()
      showToast({
        title: res.firebaseConfigured ? 'Test notification sent' : 'Firebase backend not configured',
        description: res.message,
        variant: res.sentCount > 0 ? 'success' : 'info',
      })
    } catch {
      showToast({ title: 'Failed to send test notification', variant: 'danger' })
    } finally {
      setTesting(false)
    }
  }

  return (
    <Card>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-lg font-bold text-text-primary">
            Push Notifications &amp; Registered Devices
          </h2>
          <p className="mt-1 text-xs text-text-secondary">
            Receive instant booking confirmations across your Android phone and web browsers.
          </p>
        </div>
        <Badge
          variant={
            permissionState === 'granted' && !isPushOptedOut()
              ? 'success'
              : permissionState === 'denied'
                ? 'danger'
                : 'neutral'
          }
        >
          {permissionState === 'unsupported'
            ? 'Unsupported Browser'
            : permissionState === 'denied'
              ? 'Permission Denied'
              : permissionState === 'granted' && !isPushOptedOut()
                ? 'Enabled'
                : 'Not Enabled'}
        </Badge>
      </div>

      {!webConfigured && (
        <p className="mt-3 rounded-lg border border-border-default bg-bg-subtle px-3 py-2 text-xs text-text-secondary">
          {isNative
            ? 'Android push notifications are disabled in this demo build (no Firebase google-services.json bundled).'
            : 'Web push configuration (VITE_FIREBASE_* and VAPID key) is not set in this environment.'}
        </p>
      )}

      {permissionState === 'denied' && (
        <p className="mt-3 rounded-lg bg-danger-bg px-3 py-2 text-xs text-danger">
          {isNative
            ? 'Notifications are blocked for CinePulse. Open Android Settings -> Apps -> CinePulse -> Notifications to re-enable.'
            : 'Notifications are blocked in this browser. Click the site info/lock icon in the address bar and set Notifications to Allow.'}
        </p>
      )}

      <div className="mt-4 flex flex-wrap gap-2">
        {supported && webConfigured && (
          thisDeviceRegistered && permissionState === 'granted' && !isPushOptedOut() ? (
            <Button
              size="sm"
              variant="secondary"
              disabled={busy}
              onClick={() => void handleDisableThisDevice()}
            >
              Disable on This Device
            </Button>
          ) : (
            <Button
              size="sm"
              variant="primary"
              disabled={busy || permissionState === 'denied'}
              onClick={() => void handleEnableThisDevice()}
            >
              Enable on This Device
            </Button>
          )
        )}

        <Button
          size="sm"
          variant="ghost"
          disabled={testing || devices.length === 0}
          onClick={() => void handleSendTest()}
        >
          {testing ? 'Sending…' : 'Send Test Notification'}
        </Button>
      </div>

      <div className="mt-5">
        <h3 className="text-xs font-bold uppercase tracking-wider text-text-muted">
          Active Registered Devices ({devices.length})
        </h3>
        {loadingDevices ? (
          <p className="mt-2 text-xs text-text-secondary">Loading devices…</p>
        ) : devices.length === 0 ? (
          <p className="mt-2 text-xs text-text-secondary">
            No active push devices registered for your account yet.
          </p>
        ) : (
          <ul className="mt-2 space-y-2">
            {devices.map((device) => (
              <li
                key={device.id}
                className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-border-default bg-bg-subtle px-3 py-2 text-xs"
              >
                <div className="space-y-0.5">
                  <div className="flex items-center gap-2">
                    <Badge variant="neutral">{device.platform}</Badge>
                    <span className="font-semibold text-text-primary">
                      {device.deviceIdentifier === currentDeviceId
                        ? 'This Device'
                        : device.deviceIdentifier || `Device #${device.id}`}
                    </span>
                    <span className="text-text-muted">{device.tokenPreview}</span>
                  </div>
                  {device.lastSeenAt && (
                    <p className="text-[11px] text-text-muted">
                      Last active: {formatUtcInstant(device.lastSeenAt)}
                    </p>
                  )}
                </div>
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={busy}
                  onClick={() => void handleRemoveDevice(device)}
                >
                  Remove
                </Button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Card>
  )
}
