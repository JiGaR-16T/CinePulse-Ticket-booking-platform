import type {
  MarkReadResponse,
  NotificationChannel,
  NotificationDto,
  PageResponse,
} from '../types'
import { apiClient, compactParams } from './client'

export interface MyNotificationsQuery {
  bookingId?: number
  channel?: NotificationChannel
  page?: number
  size?: number
}

export interface PushDeviceDto {
  id: number
  platform: 'ANDROID' | 'WEB' | string
  deviceIdentifier: string | null
  active: boolean
  createdAt: string | null
  lastSeenAt: string | null
  tokenPreview: string
}

export interface PushTestResponseDto {
  activeDeviceCount: number
  sentCount: number
  failedCount: number
  firebaseConfigured: boolean
  message: string
}

/** Customer notifications API module consumed in CustomerLayout & Prompt #19. */
export async function getMyNotifications(
  params: MyNotificationsQuery = {},
  signal?: AbortSignal,
): Promise<PageResponse<NotificationDto>> {
  const { data } = await apiClient.get<PageResponse<NotificationDto>>(
    '/notifications/me',
    {
      params: compactParams({
        page: params.page ?? 0,
        size: params.size ?? 20,
        bookingId: params.bookingId,
        channel: params.channel,
      }),
      signal,
    },
  )
  return data
}

export interface TelegramLinkResponseDto {
  enabled: boolean
  linked: boolean
  botUsername: string
  deepLink: string | null
}

export async function getTelegramLink(
  bookingId?: number,
): Promise<TelegramLinkResponseDto> {
  const { data } = await apiClient.get<TelegramLinkResponseDto>(
    '/notifications/telegram/link',
    { params: compactParams({ bookingId }) },
  )
  return data
}

export async function markNotificationRead(
  notificationId: number,
): Promise<MarkReadResponse> {
  const { data } = await apiClient.patch<MarkReadResponse>(
    `/notifications/${notificationId}/read`,
  )
  return data
}

export async function listMyPushDevices(
  signal?: AbortSignal,
): Promise<PushDeviceDto[]> {
  const { data } = await apiClient.get<PushDeviceDto[]>(
    '/notifications/push-tokens',
    { signal },
  )
  return data
}

export async function registerPushToken(
  platform: 'ANDROID' | 'WEB',
  token: string,
  deviceIdentifier?: string,
): Promise<PushDeviceDto> {
  const { data } = await apiClient.post<PushDeviceDto>('/notifications/push-tokens', {
    platform,
    token,
    deviceIdentifier,
  })
  return data
}

export async function deletePushToken(
  token?: string,
  deviceIdentifier?: string,
): Promise<void> {
  await apiClient.delete('/notifications/push-tokens', {
    params: compactParams({ token, deviceIdentifier }),
  })
}

export async function sendTestPushNotification(): Promise<PushTestResponseDto> {
  const { data } = await apiClient.post<PushTestResponseDto>(
    '/notifications/push-tokens/test',
  )
  return data
}
