export type UserRole = 'USER' | 'ADMIN'

export type PaymentMode = 'MOCK' | 'YOUPI' | 'STRIPE'

export type WhatsAppMode = 'MOCK' | 'TEST' | 'LIVE'

export type TicketDeliveryMode = 'M_TICKET' | 'BOX_OFFICE_PICKUP'

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  last: boolean
}

export type Page<T> = PageResponse<T>

export interface ValidationFieldError {
  field: string
  message: string
}

export interface ApiError {
  status: number
  code: string
  title: string
  detail: string
  errors: ValidationFieldError[]
  requestId?: string
  isNetworkError?: boolean
  retryAfterSeconds?: number
}
