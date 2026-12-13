import type {
  CouponPublicDto,
  CouponValidateRequest,
  CouponValidateResponse,
  CreateYoupiOrderRequest,
  CreateYoupiOrderResponse,
  PaymentStatusDto,
  SimulatePaymentRequest,
  SimulatePaymentResponse,
  YoupiConfigResponse,
  YoupiPaymentStatusResponse,
} from '../types'
import { apiClient } from './client'

/** MOCK payments & coupons API module consumed in Prompts #18-#19. */
export async function getPublicOffers(signal?: AbortSignal): Promise<CouponPublicDto[]> {
  const { data } = await apiClient.get<CouponPublicDto[]>('/offers', { signal })
  return data
}

export async function validateCoupon(
  payload: CouponValidateRequest,
): Promise<CouponValidateResponse> {
  const { data } = await apiClient.post<CouponValidateResponse>(
    '/coupons/validate',
    payload,
  )
  return data
}

export async function simulatePayment(
  payload: SimulatePaymentRequest,
  idempotencyKey: string,
): Promise<SimulatePaymentResponse> {
  const { data } = await apiClient.post<SimulatePaymentResponse>(
    '/payments/simulate',
    payload,
    {
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return data
}

export async function getPaymentStatus(
  paymentId: number,
  signal?: AbortSignal,
): Promise<PaymentStatusDto> {
  const { data } = await apiClient.get<PaymentStatusDto>(`/payments/${paymentId}`, {
    signal,
  })
  return data
}

export async function getYoupiConfig(signal?: AbortSignal): Promise<YoupiConfigResponse> {
  const { data } = await apiClient.get<YoupiConfigResponse>('/payments/youpi/config', {
    signal,
  })
  return data
}

export async function createYoupiOrder(
  payload: CreateYoupiOrderRequest,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<CreateYoupiOrderResponse> {
  const { data } = await apiClient.post<CreateYoupiOrderResponse>(
    '/payments/youpi/create-order',
    payload,
    {
      signal,
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return data
}

export async function getYoupiPaymentStatus(
  paymentId: number,
  signal?: AbortSignal,
): Promise<YoupiPaymentStatusResponse> {
  const { data } = await apiClient.get<YoupiPaymentStatusResponse>(
    `/payments/youpi/${paymentId}`,
    { signal },
  )
  return data
}
