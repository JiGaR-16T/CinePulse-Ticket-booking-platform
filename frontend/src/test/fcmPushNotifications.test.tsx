import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { PushNotificationSettingsCard } from '../components/common/PushNotificationSettingsCard'
import { ToastProvider } from '../app/ToastProvider'
import {
  cleanupPushTokenOnLogout,
  getOrCreateDeviceIdentifier,
  getStoredFcmToken,
  setStoredFcmToken,
} from '../lib/pushNotifications'
import * as notificationsApi from '../api/notifications'

describe('FCM Push Notifications (Web + Profile Settings)', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.restoreAllMocks()
  })

  it('generates and persists a stable device identifier', () => {
    const first = getOrCreateDeviceIdentifier()
    const second = getOrCreateDeviceIdentifier()
    expect(first).toBeTruthy()
    expect(second).toBe(first)
  })

  it('renders registered push devices in Profile settings and supports removing & test push', async () => {
    const deleteSpy = vi.spyOn(notificationsApi, 'deletePushToken').mockResolvedValue(undefined)
    const testSpy = vi.spyOn(notificationsApi, 'sendTestPushNotification').mockResolvedValue({
      activeDeviceCount: 1,
      sentCount: 0,
      failedCount: 0,
      firebaseConfigured: false,
      message: 'Firebase Admin credentials are not configured on the backend.',
    })

    render(
      <MemoryRouter initialEntries={['/profile']}>
        <ToastProvider>
          <Routes>
            <Route path="/profile" element={<PushNotificationSettingsCard />} />
          </Routes>
        </ToastProvider>
      </MemoryRouter>,
    )

    expect(await screen.findByText('Push Notifications & Registered Devices')).toBeInTheDocument()
    expect(await screen.findByText('pixel-demo')).toBeInTheDocument()
    expect(screen.getByText('***demo12')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Send Test Notification/i }))
    await waitFor(() => {
      expect(testSpy).toHaveBeenCalledTimes(1)
    })

    fireEvent.click(screen.getByRole('button', { name: /Remove/i }))
    await waitFor(() => {
      expect(deleteSpy).toHaveBeenCalledWith(undefined, 'pixel-demo')
    })
  })

  it('cleans up stored push token on logout', async () => {
    const deleteSpy = vi.spyOn(notificationsApi, 'deletePushToken').mockResolvedValue(undefined)
    setStoredFcmToken('stored-web-token-123')
    const deviceId = getOrCreateDeviceIdentifier()

    await cleanupPushTokenOnLogout()

    expect(deleteSpy).toHaveBeenCalledWith('stored-web-token-123', deviceId)
    expect(getStoredFcmToken()).toBeNull()
  })
})
