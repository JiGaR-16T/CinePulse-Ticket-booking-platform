import type {
  CouponPublicDto,
  CouponValidateRequest,
  CouponValidateResponse,
  CreateStripeCheckoutSessionRequest,
  CreateStripeCheckoutSessionResponse,
  CreateStripeIntentRequest,
  CreateStripeIntentResponse,
  PaymentStatusDto,
  SimulatePaymentRequest,
  SimulatePaymentResponse,
  StripeConfigResponse,
  StripePaymentStatusResponse,
} from '../types'
import { apiClient } from './client'

/** Payments & coupons API module (Stripe test mode + test-only MOCK fallback). */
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

export async function getStripeConfig(signal?: AbortSignal): Promise<StripeConfigResponse> {
  const { data } = await apiClient.get<StripeConfigResponse>('/payments/stripe/config', {
    signal,
  })
  return data
}

export async function createStripeCheckoutSession(
  payload: CreateStripeCheckoutSessionRequest,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<CreateStripeCheckoutSessionResponse> {
  const { data } = await apiClient.post<CreateStripeCheckoutSessionResponse>(
    '/payments/stripe/create-checkout-session',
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

export async function createStripeIntent(
  payload: CreateStripeIntentRequest,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<CreateStripeIntentResponse> {
  const { data } = await apiClient.post<CreateStripeIntentResponse>(
    '/payments/stripe/create-intent',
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

export async function getStripePaymentStatus(
  paymentId: number,
  signal?: AbortSignal,
): Promise<StripePaymentStatusResponse> {
  const { data } = await apiClient.get<StripePaymentStatusResponse>(
    `/payments/stripe/${paymentId}`,
    { signal },
  )
  return data
}
