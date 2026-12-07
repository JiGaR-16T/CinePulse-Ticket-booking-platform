import type { PaymentMode } from './common'

export type BookingStatus = 'HOLD' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED' | 'FAILED'

export type BookingTab = 'UPCOMING' | 'PAST' | 'CANCELLED_AND_FAILED'

export interface HoldRequest {
  showId: number
  seatIds: number[]
}

export interface HoldSeatDto {
  seatId: number
  seatNumber: string
  seatCategory: string
  seatPrice: number
}

export interface HoldResponse {
  bookingId: number
  bookingReference: string
  showId: number
  status: BookingStatus
  createdAt: string
  holdExpiresAt: string
  serverTime: string
  ticketSubtotal: number
  convenienceFee: number
  totalPrice: number
  seats: HoldSeatDto[]
}

export interface CancelHoldResponse {
  bookingId: number
  status: BookingStatus
}

export interface BookingShowSummaryDto {
  showId: number
  movieId: number
  movieTitle: string
  posterUrl: string | null
  certification: string | null
  formatCode: string
  languageName: string
  theaterId: number
  theaterName: string
  area: string | null
  cityName: string
  timezone: string
  allowsCancellation: boolean
  screenId: number
  screenName: string
  startAtUtc: string
  endAtUtc: string
  startAtLocal: string
  localDate: string
  localTime: string
  showStatus: string
}

export interface BookingPricingDto {
  ticketSubtotal: number
  convenienceFee: number
  discountAmount: number
  totalPrice: number
  couponCode: string | null
}

export interface BookingPaymentSummaryDto {
  paymentId: number
  paymentMode: PaymentMode
  providerCode: string
  paymentMethod: string
  paymentStatus: string
  amount: number
  createdAt: string
  paidAt: string | null
  transactionRef: string
}

export interface BookingRefundSummaryDto {
  refundId: number
  refundRef: string
  refundMode: PaymentMode
  refundStatus: string
  amount: number
  reason: string | null
  createdAt: string
  completedAt: string | null
}

export interface BookingStatusHistoryDto {
  oldStatus: string | null
  newStatus: string
  reason: string | null
  changedAt: string
}

export interface BookingTicketSummaryDto {
  ticketCode: string
  status: string
  deliveryMode: string
}

export interface BookingDetailDto {
  bookingId: number
  bookingReference: string
  status: BookingStatus
  createdAt: string
  holdExpiresAt: string | null
  serverTime: string
  confirmedAt: string | null
  cancelledAt: string | null
  show: BookingShowSummaryDto
  seats: HoldSeatDto[]
  pricing: BookingPricingDto
  payment: BookingPaymentSummaryDto | null
  refunds: BookingRefundSummaryDto[]
  statusHistory: BookingStatusHistoryDto[]
  canCancel: boolean
  cancelDisabledReason: string | null
  ticketSummary: BookingTicketSummaryDto | null
}

export interface BookingSummaryDto {
  bookingId: number
  bookingReference: string
  status: BookingStatus
  createdAt: string
  showId: number
  showStartAtUtc: string
  showEndAtUtc: string
  timezone: string
  localDate: string
  localTime: string
  movieId: number
  movieTitle: string
  posterUrl: string | null
  formatCode: string
  languageName: string
  theaterName: string
  screenName: string
  seatCount: number
  seatNumbers: string[]
  totalPrice: number
  hasIssuedTicket: boolean
  ticketStatus: string | null
  refundStatus: string | null
}

export interface CancelBookingRequest {
  reason?: string | null
}

export interface CancelBookingResponse {
  bookingId: number
  status: BookingStatus
  cancelledAt: string
  refundId: number | null
  refundRef: string | null
  refundMode: PaymentMode
  refundStatus: string
  refundAmount: number
}

export interface AdminBookingDto {
  bookingId: number
  bookingReference: string
  status: BookingStatus
  customerId: number
  customerName: string
  customerEmail: string
  showId: number
  movieTitle: string
  theaterName: string
  screenName: string
  showStartAtUtc: string
  seatCount: number
  seatNumbers: string[]
  ticketSubtotal: number
  convenienceFee: number
  discountAmount: number
  totalPrice: number
  paymentStatus: string | null
  paymentMode: PaymentMode | null
  refundStatus: string | null
  createdAt: string
  confirmedAt: string | null
  cancelledAt: string | null
}
