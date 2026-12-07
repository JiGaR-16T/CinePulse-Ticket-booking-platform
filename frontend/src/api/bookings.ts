import type {
  BookingDetailDto,
  BookingSummaryDto,
  BookingTab,
  CancelBookingRequest,
  CancelBookingResponse,
  CancelHoldResponse,
  CustomerTicketResponse,
  HoldRequest,
  HoldResponse,
  PageResponse,
} from '../types'
import { apiClient } from './client'

/** Booking lifecycle & ticket retrieval API module consumed in Prompts #18-#19. */
export async function createBookingHold(
  payload: HoldRequest,
  idempotencyKey: string,
): Promise<HoldResponse> {
  const { data } = await apiClient.post<HoldResponse>('/bookings/hold', payload, {
    headers: {
      'Idempotency-Key': idempotencyKey,
    },
  })
  return data
}

export async function cancelBookingHold(bookingId: number): Promise<CancelHoldResponse> {
  const { data } = await apiClient.put<CancelHoldResponse>(
    `/bookings/${bookingId}/cancel-hold`,
  )
  return data
}

export async function getBookingDetail(
  bookingId: number,
  signal?: AbortSignal,
): Promise<BookingDetailDto> {
  const { data } = await apiClient.get<BookingDetailDto>(`/bookings/${bookingId}`, {
    signal,
  })
  return data
}

export async function getMyBookings(
  params: { tab?: BookingTab; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<BookingSummaryDto>> {
  const { data } = await apiClient.get<PageResponse<BookingSummaryDto>>(
    '/bookings/user/me',
    {
      params: {
        tab: params.tab ?? 'UPCOMING',
        page: params.page ?? 0,
        size: params.size ?? 10,
      },
      signal,
    },
  )
  return data
}

export async function cancelBooking(
  bookingId: number,
  payload: CancelBookingRequest = {},
): Promise<CancelBookingResponse> {
  const { data } = await apiClient.put<CancelBookingResponse>(
    `/bookings/${bookingId}/cancel`,
    payload,
  )
  return data
}

export async function getBookingTicket(
  bookingId: number,
  signal?: AbortSignal,
): Promise<CustomerTicketResponse> {
  const { data } = await apiClient.get<CustomerTicketResponse>(
    `/bookings/${bookingId}/ticket`,
    { signal },
  )
  return data
}
