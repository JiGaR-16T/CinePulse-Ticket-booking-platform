import type {
  AdvanceFoodOrderStatusRequest,
  BookingFoodOrderDto,
  FoodItemDto,
  FoodMenuResponse,
  FoodOrderStatus,
  UpsertBookingFoodOrderRequest,
  UpsertFoodItemRequest,
} from '../types'
import { apiClient, compactParams } from './client'

export async function getPublicFoodMenu(signal?: AbortSignal): Promise<FoodMenuResponse> {
  const { data } = await apiClient.get<FoodMenuResponse>('/food/menu', { signal })
  return data
}

export async function getBookingFoodOrder(
  bookingId: number,
  signal?: AbortSignal,
): Promise<BookingFoodOrderDto | null> {
  const res = await apiClient.get<BookingFoodOrderDto>(`/bookings/${bookingId}/food`, {
    signal,
    validateStatus: (status) => status === 200 || status === 204,
  })
  return res.status === 204 ? null : res.data
}

export async function upsertBookingFoodOrder(
  bookingId: number,
  payload: UpsertBookingFoodOrderRequest,
): Promise<BookingFoodOrderDto | null> {
  const res = await apiClient.put<BookingFoodOrderDto>(`/bookings/${bookingId}/food`, payload, {
    validateStatus: (status) => status === 200 || status === 204,
  })
  return res.status === 204 ? null : res.data
}

export async function cancelBookingFoodOrder(
  bookingId: number,
): Promise<BookingFoodOrderDto> {
  const { data } = await apiClient.post<BookingFoodOrderDto>(
    `/bookings/${bookingId}/food/cancel`,
  )
  return data
}

export async function getAdminFoodMenu(signal?: AbortSignal): Promise<FoodMenuResponse> {
  const { data } = await apiClient.get<FoodMenuResponse>('/admin/food/menu', { signal })
  return data
}

export async function createAdminFoodItem(payload: UpsertFoodItemRequest): Promise<FoodItemDto> {
  const { data } = await apiClient.post<FoodItemDto>('/admin/food/items', payload)
  return data
}

export async function updateAdminFoodItem(
  itemId: number,
  payload: UpsertFoodItemRequest,
): Promise<FoodItemDto> {
  const { data } = await apiClient.put<FoodItemDto>(`/admin/food/items/${itemId}`, payload)
  return data
}

export async function listAdminFoodOrders(
  params?: { status?: FoodOrderStatus; theaterId?: number },
  signal?: AbortSignal,
): Promise<BookingFoodOrderDto[]> {
  const { data } = await apiClient.get<BookingFoodOrderDto[]>('/admin/food/orders', {
    params: compactParams(params ?? {}),
    signal,
  })
  return data
}

export async function advanceAdminFoodOrderStatus(
  orderId: number,
  payload: AdvanceFoodOrderStatusRequest,
): Promise<BookingFoodOrderDto> {
  const { data } = await apiClient.patch<BookingFoodOrderDto>(
    `/admin/food/orders/${orderId}/status`,
    payload,
  )
  return data
}

export async function simulateAdminFoodTick(): Promise<{ updatedCount: number }> {
  const { data } = await apiClient.post<{ updatedCount: number }>(
    '/admin/food/orders/simulate-step',
  )
  return data
}
