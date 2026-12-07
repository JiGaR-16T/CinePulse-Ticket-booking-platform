import type { TicketDeliveryMode } from './common'

export type TicketStatus = 'ACTIVE' | 'USED' | 'VOIDED'

export interface TicketShowInfoDto {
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
  timezone: string
  screenId: number
  screenName: string
  startAt: string
  endAt: string
  localDate: string
  localTime: string
}

export interface TicketSeatDto {
  seatId: number
  seatNumber: string
  seatCategory: string
  seatPrice: number
}

export interface CustomerTicketResponse {
  ticketCode: string
  bookingReference: string
  keyVersion: number
  ticketStatus: TicketStatus
  deliveryMode: TicketDeliveryMode
  qrPayload: string | null
  issuedAt: string
  scannedAt: string | null
  voidedAt: string | null
  showInfo: TicketShowInfoDto
  seats: TicketSeatDto[]
  demoNotice: string
}

export interface ValidateQrRequest {
  qrPayload: string
}

export interface ValidateTicketResponse {
  valid: boolean
  ticketCode: string
  status: TicketStatus
  seats: string[]
  movieTitle: string
  scannedAt: string
}

export interface ManualVerifyTicketRequest {
  bookingReference: string
  ticketCode: string
  attendeeEmailOrPhone: string
  showId: number
  reason: string
}

export interface ManualVerifyTicketResponse {
  valid: boolean
  ticketCode: string
  deliveryMode: TicketDeliveryMode
  status: TicketStatus
  verifiedByAdminId: number
  scannedAt: string
}
