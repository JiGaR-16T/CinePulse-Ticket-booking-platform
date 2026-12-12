export interface ReleaseReminderDto {
  movieId: number
  createdAt: string
}

export type SupportTicketCategory = 'BOOKING' | 'PAYMENT_DEMO' | 'CANCELLATION' | 'ACCOUNT' | 'OTHER'
export type SupportTicketStatus = 'OPEN' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'

export interface SupportTicketDto {
  id: number
  ticketRef: string
  userId: number
  userEmail: string
  category: SupportTicketCategory | string
  subject: string
  message: string
  status: SupportTicketStatus | string
  adminReply: string | null
  createdAt: string
  updatedAt: string
}

export interface CreateSupportTicketRequest {
  category: SupportTicketCategory
  subject: string
  message: string
}

export interface UpdateSupportTicketRequest {
  status: SupportTicketStatus
  adminReply?: string | null
}

export type EventCategory = 'CONCERT' | 'COMEDY' | 'THEATRE' | 'SPORTS' | 'FESTIVAL'

export interface EventDto {
  id: number
  title: string
  category: EventCategory | string
  cityId: number
  cityName: string
  venueName: string
  artistName: string | null
  description: string | null
  posterUrl: string | null
  eventDate: string
  basePrice: number
  availableSeats: number
  isActive: boolean
}

export interface AdminEventRequest {
  title: string
  category: EventCategory | string
  cityId: number
  venueName: string
  artistName?: string | null
  description?: string | null
  posterUrl?: string | null
  eventDate: string
  basePrice: number
  availableSeats: number
  isActive: boolean
}

export interface EventBookingDto {
  id: number
  bookingRef: string
  eventId: number
  eventTitle: string
  venueName: string
  eventDate: string
  quantity: number
  totalAmount: number
  status: string
  paymentMode: string
  createdAt: string
}

export interface LoyaltyTransactionDto {
  id: number
  bookingId: number | null
  deltaPoints: number
  reason: string
  createdAt: string
}

export interface LoyaltySummaryDto {
  pointsBalance: number
  lifetimeEarned: number
  demoProgramme: boolean
  transactions: LoyaltyTransactionDto[]
}

export interface BookEventRequest {
  quantity: number
}

export interface UpdateSystemSettingRequest {
  value: string
}

export interface SystemSettingDto {
  key: string
  value: string
  description: string
  updatedAt: string
}
