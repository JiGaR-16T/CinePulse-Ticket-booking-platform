import type {
  AdminBookingDto,
  AdminCouponDto,
  AdminCouponRequest,
  AdminNotificationsResponse,
  AdminPaymentDto,
  AdminRefundDto,
  AdminRetryRequest,
  AdminRetryResponse,
  AdminReviewDto,
  AdminShowDto,
  AdminUserSummaryDto,
  BookingStatus,
  CancelBookingRequest,
  CancelBookingResponse,
  ChangeUserRoleRequest,
  CreateShowRequest,
  ManualVerifyTicketRequest,
  ManualVerifyTicketResponse,
  NotificationChannel,
  PageResponse,
  PaymentMethod,
  PaymentMode,
  PaymentStatus,
  RefundStatus,
  ShowCancelResponse,
  ShowStatus,
  UpdateUserStatusRequest,
  UserRoleChangeResponse,
  UserStatusResponse,
  ValidateQrRequest,
  ValidateTicketResponse,
} from '../types'
import { apiClient, compactParams } from './client'

/** Admin operations API module consumed in Prompts #20-#21. */
export async function listAdminUsers(
  params: { search?: string; role?: string; isActive?: boolean; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminUserSummaryDto>> {
  const { data } = await apiClient.get<PageResponse<AdminUserSummaryDto>>('/admin/users', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function updateAdminUserStatus(
  id: number,
  payload: UpdateUserStatusRequest,
): Promise<UserStatusResponse> {
  const { data } = await apiClient.patch<UserStatusResponse>(
    `/admin/users/${id}/status`,
    payload,
  )
  return data
}

export async function changeAdminUserRole(
  id: number,
  payload: ChangeUserRoleRequest,
): Promise<UserRoleChangeResponse> {
  const { data } = await apiClient.patch<UserRoleChangeResponse>(
    `/admin/users/${id}/role`,
    payload,
  )
  return data
}

export async function listAdminShows(
  params: {
    movieId?: number
    theaterId?: number
    screenId?: number
    status?: ShowStatus
    from?: string
    to?: string
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminShowDto>> {
  const { data } = await apiClient.get<PageResponse<AdminShowDto>>('/admin/shows', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function createAdminShow(payload: CreateShowRequest): Promise<AdminShowDto> {
  const { data } = await apiClient.post<AdminShowDto>('/admin/shows', payload)
  return data
}

export async function cancelAdminShow(id: number): Promise<ShowCancelResponse> {
  const { data } = await apiClient.put<ShowCancelResponse>(`/admin/shows/${id}/cancel`)
  return data
}

export async function listAdminBookings(
  params: {
    status?: BookingStatus
    showId?: number
    ref?: string
    from?: string
    to?: string
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminBookingDto>> {
  const { data } = await apiClient.get<PageResponse<AdminBookingDto>>('/admin/bookings', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function overrideCancelAdminBooking(
  id: number,
  payload: CancelBookingRequest = {},
): Promise<CancelBookingResponse> {
  const { data } = await apiClient.put<CancelBookingResponse>(
    `/admin/bookings/${id}/cancel`,
    payload,
  )
  return data
}

export async function listAdminPayments(
  params: {
    paymentStatus?: PaymentStatus
    paymentMode?: PaymentMode
    method?: PaymentMethod
    transactionRef?: string
    from?: string
    to?: string
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminPaymentDto>> {
  const { data } = await apiClient.get<PageResponse<AdminPaymentDto>>('/admin/payments', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function listAdminRefunds(
  params: {
    refundStatus?: RefundStatus
    refundMode?: PaymentMode
    bookingId?: number
    refundRef?: string
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminRefundDto>> {
  const { data } = await apiClient.get<PageResponse<AdminRefundDto>>('/admin/refunds', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function retryAdminRefund(id: number): Promise<AdminRefundDto> {
  const { data } = await apiClient.post<AdminRefundDto>(`/admin/refunds/${id}/retry`)
  return data
}

export async function validateTicketQr(
  payload: ValidateQrRequest,
): Promise<ValidateTicketResponse> {
  const { data } = await apiClient.post<ValidateTicketResponse>(
    '/admin/tickets/validate',
    payload,
  )
  return data
}

export async function manualVerifyTicket(
  payload: ManualVerifyTicketRequest,
): Promise<ManualVerifyTicketResponse> {
  const { data } = await apiClient.post<ManualVerifyTicketResponse>(
    '/admin/tickets/manual-verify',
    payload,
  )
  return data
}

export async function listAdminCoupons(
  params: { search?: string; isActive?: boolean; page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminCouponDto>> {
  const { data } = await apiClient.get<PageResponse<AdminCouponDto>>('/admin/coupons', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function createAdminCoupon(payload: AdminCouponRequest): Promise<AdminCouponDto> {
  const { data } = await apiClient.post<AdminCouponDto>('/admin/coupons', payload)
  return data
}

export async function updateAdminCoupon(
  id: number,
  payload: AdminCouponRequest,
): Promise<AdminCouponDto> {
  const { data } = await apiClient.put<AdminCouponDto>(`/admin/coupons/${id}`, payload)
  return data
}

export async function deleteAdminCoupon(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/coupons/${id}`)
}

export async function listAdminReviews(
  params: {
    movieId?: number
    userId?: number
    minRating?: number
    maxRating?: number
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AdminReviewDto>> {
  const { data } = await apiClient.get<PageResponse<AdminReviewDto>>('/admin/reviews', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function deleteAdminReview(id: number): Promise<void> {
  await apiClient.delete<void>(`/admin/reviews/${id}`)
}

export async function listAdminNotifications(
  params: {
    deliveryMode?: string
    status?: string
    channel?: NotificationChannel
    bookingReference?: string
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<AdminNotificationsResponse> {
  const { data } = await apiClient.get<AdminNotificationsResponse>('/admin/notifications', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function retryAdminNotification(
  id: number,
  payload: AdminRetryRequest,
): Promise<AdminRetryResponse> {
  const { data } = await apiClient.post<AdminRetryResponse>(
    `/admin/notifications/${id}/retry`,
    payload,
  )
  return data
}
