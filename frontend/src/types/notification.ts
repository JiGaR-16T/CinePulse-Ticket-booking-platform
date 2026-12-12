import type { PageResponse, WhatsAppMode } from './common'

export type NotificationEventType =
  | 'BOOKING_CONFIRMED'
  | 'BOOKING_CANCELLED'
  | 'REFUND_PROCESSED'
  | 'HOLD_EXPIRED'

export type NotificationChannel = 'IN_APP' | 'WHATSAPP'

export type NotificationStatus =
  | 'PENDING'
  | 'MOCK_GENERATED'
  | 'QUEUED'
  | 'SENDING'
  | 'ACCEPTED_BY_PROVIDER'
  | 'SENT'
  | 'DELIVERED'
  | 'READ'
  | 'FAILED'
  | 'DELIVERY_UNKNOWN'
  | 'SKIPPED_NO_CONSENT'
  | 'UNAVAILABLE'

export interface NotificationDto {
  id: number
  bookingId: number | null
  eventType: NotificationEventType
  channel: NotificationChannel
  deliveryMode: WhatsAppMode
  status: NotificationStatus
  renderedMessage: string
  inAppRead: boolean
  createdAt: string
  sentAt: string | null
  deliveredAt: string | null
  failureReason: string | null
}

export interface MarkReadResponse {
  id: number
  inAppRead: boolean
}

export interface PushTestResponse {
  activeDeviceCount: number
  sentCount: number
  failedCount: number
  firebaseConfigured: boolean
  message: string
}

export interface AdminConfigSummary {
  whatsappMode: string
  paymentMode: string
  graphApiVersion: string
  testEnabled: boolean
  liveEnabled: boolean
}

export interface LastProviderResponseSummary {
  httpStatus: number | null
  providerStatus: string | null
  providerMessageId: string | null
  errorCode: string | null
  errorDetail: string | null
  recordedAt: string
}

export interface NotificationAttemptDto {
  id: number
  attemptNumber: number
  deliveryMode: WhatsAppMode
  httpStatus: number | null
  providerStatus: string | null
  providerMessageId: string | null
  errorCode: string | null
  errorDetail: string | null
  attemptedAt: string
}

export interface AdminNotificationItemDto {
  id: number
  userId: number
  bookingId: number | null
  bookingReference: string | null
  eventType: NotificationEventType
  channel: NotificationChannel
  deliveryMode: WhatsAppMode
  destinationMasked: string | null
  templateName: string | null
  status: NotificationStatus
  inAppRead: boolean
  providerMessageId: string | null
  reservedAttemptCount: number
  knownOutboundAttemptCount: number
  retryCount: number
  manualRetryCount: number
  webhookEventCount: number
  hasUnmatchedWebhooks: boolean
  lastAttemptAt: string | null
  lastProviderResponse: LastProviderResponseSummary | null
  failureReason: string | null
  autoRetrySafe: boolean
  requiresAdminIntervention: boolean
  leaseExpired: boolean
  lockedBy: string | null
  lockedUntil: string | null
  nextRetryAt: string | null
  createdAt: string
  updatedAt: string
  sentAt: string | null
  deliveredAt: string | null
  attempts: NotificationAttemptDto[]
}

export interface AdminNotificationsResponse {
  config: AdminConfigSummary
  unmatchedGlobalWebhookCount: number
  notifications: PageResponse<AdminNotificationItemDto>
}

export interface AdminRetryRequest {
  confirmDuplicateRisk?: boolean
  reason: string
}

export interface AdminRetryResponse {
  notificationId: number
  status: NotificationStatus
  reservedAttemptCount: number
  providerMessageId: string | null
  failureReason: string | null
  updatedAt: string
}

export interface RegisterPushTokenRequest {
  platform: 'ANDROID' | 'WEB'
  token: string
}

export interface DeletePushTokenRequest {
  token: string
}

export interface PushTokenResponse {
  id: number
  platform: string
  active: boolean
  lastSeenAt: string
}
