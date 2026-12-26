import type { PaymentMode, TicketDeliveryMode, WhatsAppMode } from './common'
import type { BookingStatus } from './booking'
import type { NotificationStatus } from './notification'

export type PaymentMethod = 'UPI' | 'CARD' | 'NET_BANKING' | 'WALLET'

export type PaymentStatus =
  | 'PENDING'
  | 'SUCCESS'
  | 'FAILED'
  | 'CANCELLED'
  | 'TIMED_OUT'
  | 'NEEDS_REFUND'

export type PaymentProviderCode = 'MOCK_GATEWAY' | 'YOUPI_PG' | 'STRIPE'

export type SimulatedPaymentOutcome = 'SUCCESS' | 'FAILED' | 'CANCELLED' | 'TIMED_OUT'

export interface SimulatePaymentRequest {
  bookingId: number
  paymentMethod: PaymentMethod
  couponCode?: string | null
  deliveryMode?: TicketDeliveryMode
  simulateOutcome: SimulatedPaymentOutcome
}

export interface SimulatePaymentResponse {
  paymentId: number
  bookingId: number
  bookingReference: string
  bookingStatus: BookingStatus
  paymentStatus: PaymentStatus
  paymentMode: PaymentMode
  providerCode: PaymentProviderCode
  amountPaid: number
  transactionRef: string
  createdAt: string
  paidAt: string | null
  ticketCode?: string | null
  whatsappMode: WhatsAppMode
  notificationStatus?: NotificationStatus | null
  simulated: boolean
}

export interface PaymentStatusDto {
  paymentStatus: PaymentStatus
  paymentMode: PaymentMode
  providerCode: PaymentProviderCode
  createdAt: string
  paidAt: string | null
  transactionRef: string
}

export interface AdminPaymentDto {
  id: number
  bookingId: number
  bookingReference: string
  userId: number
  userName: string
  userEmail: string
  amount: number
  paymentStatus: PaymentStatus
  paymentMethod: PaymentMethod
  paymentMode: PaymentMode
  providerCode: string
  transactionRef: string
  createdAt: string
  paidAt: string | null
  externalPaymentId?: string | null
  utr?: string | null
  settlementState?: string | null
}

export interface StripeConfigResponse {
  enabled: boolean
  publishableKey: string | null
  testMode: boolean
}

export interface CreateStripeIntentRequest {
  bookingId: number
  couponCode?: string | null
  deliveryMode?: TicketDeliveryMode
}

export interface CreateStripeCheckoutSessionRequest {
  bookingId: number
  couponCode?: string | null
  deliveryMode?: TicketDeliveryMode
  returnBaseUrl?: string
}

export interface CreateStripeCheckoutSessionResponse {
  paymentId: number
  bookingId: number
  bookingReference: string
  sessionId: string
  checkoutUrl: string
  amount: number
  amountPaise: number
  currency: string
  paymentStatus: PaymentStatus
  paymentMode: PaymentMode
  providerCode: PaymentProviderCode
  bookingStatus: BookingStatus
  transactionRef: string
  holdExpiresAt: string | null
  createdAt: string
}

export interface CreateStripeIntentResponse {
  paymentId: number
  bookingId: number
  bookingReference: string
  paymentIntentId: string
  clientSecret: string
  amount: number
  amountPaise: number
  currency: string
  paymentStatus: PaymentStatus
  paymentMode: PaymentMode
  providerCode: PaymentProviderCode
  bookingStatus: BookingStatus
  transactionRef: string
  holdExpiresAt: string
  createdAt: string
}

export interface StripePaymentStatusResponse {
  paymentId: number
  bookingId: number
  bookingReference: string
  bookingStatus: BookingStatus
  paymentStatus: PaymentStatus
  paymentMode: PaymentMode
  providerCode: PaymentProviderCode
  paymentIntentId?: string | null
  settlementState?: string | null
  amount: number
  transactionRef: string
  createdAt: string
  paidAt: string | null
  ticketCode?: string | null
}

export type DiscountType = 'PERCENTAGE' | 'FLAT'

export interface CouponPublicDto {
  id: number
  code: string
  description: string
  discountType: DiscountType
  discountValue: number
  maxDiscount: number | null
  discountDescription: string
  minOrderAmount: number
  validFrom: string
  validUntil: string
}

export interface CouponValidateRequest {
  bookingId: number
  code: string
}

export interface CouponValidateResponse {
  valid: boolean
  code: string
  discountAmount: number
  finalTotal: number
  message: string
}

export interface AdminCouponDto {
  id: number
  code: string
  description: string
  discountType: DiscountType
  discountValue: number
  maxDiscount: number | null
  minOrderAmount: number
  validFrom: string
  validUntil: string
  usageLimit: number
  usedCount: number
  maxUsesPerUser: number
  isActive: boolean
}

export interface AdminCouponRequest {
  code: string
  description: string
  discountType: DiscountType
  discountValue: number
  maxDiscount?: number | null
  minOrderAmount: number
  validFrom: string
  validUntil: string
  usageLimit: number
  maxUsesPerUser: number
  isActive: boolean
}

export type RefundStatus = 'INITIATED' | 'PROCESSED' | 'FAILED'

export interface CancellationRefundResult {
  refundId: number | null
  refundRef: string | null
  refundMode: PaymentMode
  refundStatus: string
  refundAmount: number
}

export interface AdminRefundDto {
  id: number
  refundRef: string
  bookingId: number
  bookingReference: string
  paymentId: number
  paymentTransactionRef: string
  customerEmail: string
  refundMode: PaymentMode
  refundStatus: RefundStatus
  amount: number
  reason: string | null
  initiatedByUserId: number | null
  createdAt: string
  completedAt: string | null
}
