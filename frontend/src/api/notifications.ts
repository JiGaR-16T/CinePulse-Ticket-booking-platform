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

export async function markNotificationRead(
  notificationId: number,
): Promise<MarkReadResponse> {
  const { data } = await apiClient.patch<MarkReadResponse>(
    `/notifications/${notificationId}/read`,
  )
  return data
}
