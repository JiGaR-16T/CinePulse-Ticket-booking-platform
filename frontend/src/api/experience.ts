import { apiClient } from './client'
import type {
  AdminEventRequest,
  CreateSupportTicketRequest,
  EventBookingDto,
  EventDto,
  LoyaltySummaryDto,
  ReleaseReminderDto,
  SupportTicketDto,
  SystemSettingDto,
  UpdateSupportTicketRequest,
} from '../types'

export async function listReleaseReminders(signal?: AbortSignal): Promise<ReleaseReminderDto[]> {
  const res = await apiClient.get<ReleaseReminderDto[]>('/reminders', { signal })
  return res.data
}

export async function addReleaseReminder(movieId: number): Promise<ReleaseReminderDto> {
  const res = await apiClient.post<ReleaseReminderDto>(`/reminders/${movieId}`)
  return res.data
}

export async function removeReleaseReminder(movieId: number): Promise<void> {
  await apiClient.delete(`/reminders/${movieId}`)
}

export async function listMySupportTickets(signal?: AbortSignal): Promise<SupportTicketDto[]> {
  const res = await apiClient.get<SupportTicketDto[]>('/support/tickets', { signal })
  return res.data
}

export async function createSupportTicket(
  body: CreateSupportTicketRequest,
): Promise<SupportTicketDto> {
  const res = await apiClient.post<SupportTicketDto>('/support/tickets', body)
  return res.data
}

export async function listPublicEvents(
  params?: { cityId?: number; category?: string },
  signal?: AbortSignal,
): Promise<EventDto[]> {
  const res = await apiClient.get<EventDto[]>('/events', { params, signal })
  return res.data
}

export async function getPublicEvent(id: number, signal?: AbortSignal): Promise<EventDto> {
  const res = await apiClient.get<EventDto>(`/events/${id}`, { signal })
  return res.data
}

export async function bookEvent(id: number, quantity: number): Promise<EventBookingDto> {
  const res = await apiClient.post<EventBookingDto>(`/events/${id}/book`, { quantity })
  return res.data
}

export async function listMyEventBookings(signal?: AbortSignal): Promise<EventBookingDto[]> {
  const res = await apiClient.get<EventBookingDto[]>('/events/bookings/me', { signal })
  return res.data
}

export async function getMyLoyalty(signal?: AbortSignal): Promise<LoyaltySummaryDto> {
  const res = await apiClient.get<LoyaltySummaryDto>('/loyalty/me', { signal })
  return res.data
}

export async function listAdminSupportTickets(
  status?: string,
  signal?: AbortSignal,
): Promise<SupportTicketDto[]> {
  const res = await apiClient.get<SupportTicketDto[]>('/admin/support/tickets', {
    params: status ? { status } : undefined,
    signal,
  })
  return res.data
}

export async function updateAdminSupportTicket(
  id: number,
  body: UpdateSupportTicketRequest,
): Promise<SupportTicketDto> {
  const res = await apiClient.patch<SupportTicketDto>(`/admin/support/tickets/${id}`, body)
  return res.data
}

export async function listAdminEvents(signal?: AbortSignal): Promise<EventDto[]> {
  const res = await apiClient.get<EventDto[]>('/admin/events', { signal })
  return res.data
}

export async function createAdminEvent(body: AdminEventRequest): Promise<EventDto> {
  const res = await apiClient.post<EventDto>('/admin/events', body)
  return res.data
}

export async function updateAdminEvent(id: number, body: AdminEventRequest): Promise<EventDto> {
  const res = await apiClient.put<EventDto>(`/admin/events/${id}`, body)
  return res.data
}

export async function deactivateAdminEvent(id: number): Promise<void> {
  await apiClient.delete(`/admin/events/${id}`)
}

export async function listSystemSettings(signal?: AbortSignal): Promise<SystemSettingDto[]> {
  const res = await apiClient.get<SystemSettingDto[]>('/admin/settings', { signal })
  return res.data
}

export async function updateSystemSetting(key: string, value: string): Promise<SystemSettingDto> {
  const res = await apiClient.put<SystemSettingDto>(`/admin/settings/${encodeURIComponent(key)}`, {
    value,
  })
  return res.data
}
