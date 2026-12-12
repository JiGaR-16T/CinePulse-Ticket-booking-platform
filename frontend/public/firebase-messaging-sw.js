/* CinePulse Firebase Cloud Messaging Service Worker
 * Served at /firebase-messaging-sw.js in both Vite dev and production builds.
 * Public Firebase config is injected via query parameters on registration.
 */

importScripts('https://www.gstatic.com/firebasejs/11.10.0/firebase-app-compat.js')
importScripts('https://www.gstatic.com/firebasejs/11.10.0/firebase-messaging-compat.js')

function readConfigFromUrl() {
  try {
    const params = new URL(self.location.href).searchParams
    const apiKey = params.get('apiKey') || ''
    const projectId = params.get('projectId') || ''
    const messagingSenderId = params.get('messagingSenderId') || ''
    const appId = params.get('appId') || ''
    if (!apiKey || !projectId || !messagingSenderId || !appId) {
      return null
    }
    return {
      apiKey,
      authDomain: params.get('authDomain') || `${projectId}.firebaseapp.com`,
      projectId,
      storageBucket: params.get('storageBucket') || '',
      messagingSenderId,
      appId,
    }
  } catch {
    return null
  }
}

const firebaseConfig = readConfigFromUrl()

if (firebaseConfig && typeof firebase !== 'undefined') {
  try {
    firebase.initializeApp(firebaseConfig)
    const messaging = firebase.messaging()

    messaging.onBackgroundMessage((payload) => {
      const data = payload.data || {}
      const title =
        (payload.notification && payload.notification.title) ||
        data.title ||
        'Booking Confirmed! 🎬'
      const body =
        (payload.notification && payload.notification.body) ||
        data.body ||
        'Your CinePulse ticket is ready.'
      const targetRoute =
        data.route ||
        (data.bookingId ? `/bookings/${data.bookingId}/confirmation` : '/bookings')

      self.registration.showNotification(title, {
        body,
        icon: '/favicon.ico',
        tag: data.bookingId ? `cinepulse-booking-${data.bookingId}` : 'cinepulse-push',
        data: {
          bookingId: data.bookingId || '',
          route: targetRoute,
          notificationType: data.notificationType || data.eventType || 'BOOKING_CONFIRMED',
        },
      })
    })
  } catch {
    // Degrade gracefully if Firebase compat initialization fails in an unsupported SW environment
  }
}

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const data = (event.notification && event.notification.data) || {}
  const targetPath =
    data.route ||
    (data.bookingId ? `/bookings/${data.bookingId}/confirmation` : '/bookings')
  const targetUrl = new URL(targetPath, self.location.origin).href

  event.waitUntil(
    self.clients
      .matchAll({ type: 'window', includeUncontrolled: true })
      .then((clientList) => {
        for (const client of clientList) {
          if (client.url.startsWith(self.location.origin) && 'focus' in client) {
            client.postMessage({
              type: 'CINEPULSE_PUSH_NAVIGATE',
              route: targetPath,
              bookingId: data.bookingId || null,
            })
            return client.focus()
          }
        }
        if (self.clients.openWindow) {
          return self.clients.openWindow(targetUrl)
        }
        return undefined
      }),
  )
})
