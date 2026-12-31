import { Capacitor } from '@capacitor/core'
import { initializeApp, getApps, type FirebaseApp } from 'firebase/app'
import {
  deleteToken,
  getMessaging,
  getToken,
  isSupported as isFirebaseMessagingSupported,
  onMessage,
  type Messaging,
  type Unsubscribe,
} from 'firebase/messaging'
import { deletePushToken, registerPushToken } from '../api/notifications'

const DEVICE_ID_KEY = 'cinepulse.device_id'
const ACTIVE_TOKEN_KEY = 'cinepulse.fcm_token'
const PROMPT_DISMISSED_KEY = 'cinepulse.push_prompt_dismissed'
const OPTED_OUT_KEY = 'cinepulse.push_opted_out'

export interface FirebaseWebConfig {
  apiKey: string
  authDomain: string
  projectId: string
  storageBucket: string
  messagingSenderId: string
  appId: string
  vapidKey: string
}

export function getFirebaseWebConfig(): FirebaseWebConfig {
  const env = import.meta.env
  const projectId = (env.VITE_FIREBASE_PROJECT_ID ?? '').trim()
  return {
    apiKey: (env.VITE_FIREBASE_API_KEY ?? '').trim(),
    authDomain: (env.VITE_FIREBASE_AUTH_DOMAIN ?? (projectId ? `${projectId}.firebaseapp.com` : '')).trim(),
    projectId,
    storageBucket: (env.VITE_FIREBASE_STORAGE_BUCKET ?? '').trim(),
    messagingSenderId: (env.VITE_FIREBASE_MESSAGING_SENDER_ID ?? '').trim(),
    appId: (env.VITE_FIREBASE_APP_ID ?? '').trim(),
    vapidKey: (env.VITE_FIREBASE_VAPID_KEY ?? '').trim(),
  }
}

export function isNativePushConfigured(): boolean {
  return String(import.meta.env.VITE_ANDROID_PUSH_ENABLED ?? '').toLowerCase() === 'true'
}

export function isWebPushConfigured(): boolean {
  const cfg = getFirebaseWebConfig()
  return Boolean(
    cfg.apiKey &&
      cfg.projectId &&
      cfg.messagingSenderId &&
      cfg.appId &&
      cfg.vapidKey,
  )
}

export function getOrCreateDeviceIdentifier(): string {
  try {
    const existing = localStorage.getItem(DEVICE_ID_KEY)
    if (existing) return existing
    const generated =
      typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID()
        : `cp-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
    localStorage.setItem(DEVICE_ID_KEY, generated)
    return generated
  } catch {
    return `cp-${Date.now()}`
  }
}

export function getStoredFcmToken(): string | null {
  try {
    return localStorage.getItem(ACTIVE_TOKEN_KEY)
  } catch {
    return null
  }
}

export function setStoredFcmToken(token: string | null): void {
  try {
    if (token) {
      localStorage.setItem(ACTIVE_TOKEN_KEY, token)
    } else {
      localStorage.removeItem(ACTIVE_TOKEN_KEY)
    }
  } catch {
    // ignore storage errors
  }
}

export function isPushPromptDismissed(): boolean {
  try {
    return localStorage.getItem(PROMPT_DISMISSED_KEY) === 'true'
  } catch {
    return false
  }
}

export function setPushPromptDismissed(dismissed: boolean): void {
  try {
    if (dismissed) {
      localStorage.setItem(PROMPT_DISMISSED_KEY, 'true')
    } else {
      localStorage.removeItem(PROMPT_DISMISSED_KEY)
    }
  } catch {
    // ignore
  }
}

export function isPushOptedOut(): boolean {
  try {
    return localStorage.getItem(OPTED_OUT_KEY) === 'true'
  } catch {
    return false
  }
}

export function setPushOptedOut(optedOut: boolean): void {
  try {
    if (optedOut) {
      localStorage.setItem(OPTED_OUT_KEY, 'true')
    } else {
      localStorage.removeItem(OPTED_OUT_KEY)
    }
  } catch {
    // ignore
  }
}

export async function isWebPushSupported(): Promise<boolean> {
  if (Capacitor.isNativePlatform()) return false
  if (typeof window === 'undefined') return false
  if (!('Notification' in window) || !('serviceWorker' in navigator)) return false
  try {
    return await isFirebaseMessagingSupported()
  } catch {
    return false
  }
}

let cachedWebApp: FirebaseApp | null = null
let cachedMessaging: Messaging | null = null

function getOrInitWebMessaging(): Messaging | null {
  if (!isWebPushConfigured()) return null
  const cfg = getFirebaseWebConfig()
  if (!cachedWebApp) {
    cachedWebApp =
      getApps().find((a) => a.name === 'cinepulse-web') ??
      initializeApp(
        {
          apiKey: cfg.apiKey,
          authDomain: cfg.authDomain,
          projectId: cfg.projectId,
          storageBucket: cfg.storageBucket || undefined,
          messagingSenderId: cfg.messagingSenderId,
          appId: cfg.appId,
        },
        'cinepulse-web',
      )
  }
  if (!cachedMessaging) {
    cachedMessaging = getMessaging(cachedWebApp)
  }
  return cachedMessaging
}

function buildServiceWorkerUrl(): string {
  const cfg = getFirebaseWebConfig()
  const params = new URLSearchParams({
    apiKey: cfg.apiKey,
    authDomain: cfg.authDomain,
    projectId: cfg.projectId,
    storageBucket: cfg.storageBucket,
    messagingSenderId: cfg.messagingSenderId,
    appId: cfg.appId,
  })
  return `/firebase-messaging-sw.js?${params.toString()}`
}

export async function registerWebPushDevice(requestPermissionIfDefault: boolean): Promise<{
  status: 'registered' | 'denied' | 'unsupported' | 'unconfigured' | 'prompt_needed' | 'error'
  token?: string
}> {
  if (!isWebPushConfigured()) {
    return { status: 'unconfigured' }
  }
  if (!(await isWebPushSupported())) {
    return { status: 'unsupported' }
  }

  let permission = Notification.permission
  if (permission === 'default') {
    if (!requestPermissionIfDefault) {
      return { status: 'prompt_needed' }
    }
    permission = await Notification.requestPermission()
  }

  if (permission !== 'granted') {
    return { status: 'denied' }
  }

  try {
    const messaging = getOrInitWebMessaging()
    if (!messaging) return { status: 'unconfigured' }

    const swReg = await navigator.serviceWorker.register(buildServiceWorkerUrl(), {
      scope: '/',
    })
    const cfg = getFirebaseWebConfig()
    const token = await getToken(messaging, {
      vapidKey: cfg.vapidKey,
      serviceWorkerRegistration: swReg,
    })
    if (!token) {
      return { status: 'error' }
    }

    const deviceIdentifier = getOrCreateDeviceIdentifier()
    await registerPushToken('WEB', token, deviceIdentifier)
    setStoredFcmToken(token)
    setPushOptedOut(false)
    return { status: 'registered', token }
  } catch {
    return { status: 'error' }
  }
}

export function subscribeWebForegroundMessages(
  onPayload: (payload: {
    title: string
    body?: string
    bookingId?: string
    route?: string
  }) => void,
): Unsubscribe | null {
  try {
    const messaging = getOrInitWebMessaging()
    if (!messaging) return null
    return onMessage(messaging, (payload) => {
      const data = payload.data ?? {}
      const title = payload.notification?.title ?? data.title ?? 'CinePulse Update'
      const body = payload.notification?.body ?? data.body
      const bookingId = data.bookingId
      const route =
        data.route ?? (bookingId ? `/bookings/${bookingId}/confirmation` : undefined)
      onPayload({ title, body, bookingId, route })
    })
  } catch {
    return null
  }
}

export async function disableThisDevicePush(): Promise<void> {
  const token = getStoredFcmToken()
  const deviceIdentifier = getOrCreateDeviceIdentifier()
  setPushOptedOut(true)
  try {
    if (token || deviceIdentifier) {
      await deletePushToken(token ?? undefined, deviceIdentifier)
    }
  } catch {
    // Best-effort server cleanup
  }
  if (!Capacitor.isNativePlatform()) {
    try {
      const messaging = getOrInitWebMessaging()
      if (messaging) {
        await deleteToken(messaging)
      }
    } catch {
      // ignore if token already invalid
    }
  }
  setStoredFcmToken(null)
}

export async function cleanupPushTokenOnLogout(): Promise<void> {
  const token = getStoredFcmToken()
  const deviceIdentifier = getOrCreateDeviceIdentifier()
  if (!token && !deviceIdentifier) return

  try {
    await deletePushToken(token ?? undefined, deviceIdentifier)
  } catch {
    // Never block logout if push cleanup fails
  }

  if (!Capacitor.isNativePlatform()) {
    try {
      const messaging = getOrInitWebMessaging()
      if (messaging) {
        await deleteToken(messaging)
      }
    } catch {
      // ignore
    }
  }
  setStoredFcmToken(null)
}
