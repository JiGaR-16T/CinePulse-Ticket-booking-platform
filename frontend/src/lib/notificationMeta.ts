import type { BadgeVariant } from '../components/ui/Badge'
import type { NotificationStatus, WhatsAppMode } from '../types'

export interface NotificationStatusMeta {
  label: string
  variant: BadgeVariant
  description: string
}

export const WHATSAPP_MOCK_BADGE_COPY = 'Demo WhatsApp Preview — Not Sent Externally'
export const WHATSAPP_MOCK_BUBBLE_COPY = 'Demonstration Preview — No External Message Sent'
export const WHATSAPP_FAILURE_INFO_COPY =
  'WhatsApp delivery failed; ticket safely stored in My Bookings'

export const NOTIFICATION_STATUS_META: Record<NotificationStatus, NotificationStatusMeta> = {
  PENDING: {
    label: 'Pending',
    variant: 'warning',
    description: 'Notification record created and awaiting dispatch.',
  },
  MOCK_GENERATED: {
    label: 'Demo Preview',
    variant: 'info',
    description: 'Generated locally in MOCK mode — not transmitted over WhatsApp.',
  },
  QUEUED: {
    label: 'Queued',
    variant: 'warning',
    description: 'Queued in the transactional outbox for WhatsApp TEST dispatch.',
  },
  SENDING: {
    label: 'Sending',
    variant: 'warning',
    description: 'Worker currently transmitting request to WhatsApp Cloud API.',
  },
  ACCEPTED_BY_PROVIDER: {
    label: 'Accepted by WhatsApp provider',
    variant: 'info',
    description: 'Accepted by Meta Graph API; awaiting asynchronous delivery webhook.',
  },
  SENT: {
    label: 'Sent',
    variant: 'info',
    description: 'Provider reported message dispatched toward handset.',
  },
  DELIVERED: {
    label: 'Delivered',
    variant: 'success',
    description: 'Confirmed delivered to recipient device.',
  },
  READ: {
    label: 'Read',
    variant: 'success',
    description: 'Confirmed read by recipient.',
  },
  FAILED: {
    label: 'Delivery Failed',
    variant: 'danger',
    description: 'Delivery failed; your booking and digital ticket remain safe in My Bookings.',
  },
  DELIVERY_UNKNOWN: {
    label: 'Delivery Unknown',
    variant: 'warning',
    description: 'Ambiguous provider response; awaiting webhook or admin reconciliation.',
  },
  SKIPPED_NO_CONSENT: {
    label: 'Skipped (No Opt-In)',
    variant: 'neutral',
    description: 'External WhatsApp send skipped because WhatsApp opt-in consent is disabled.',
  },
  UNAVAILABLE: {
    label: 'Unavailable',
    variant: 'neutral',
    description: 'WhatsApp dispatch unavailable for current configuration.',
  },
}

const NON_FINAL_TEST_STATUSES = new Set<NotificationStatus>([
  'QUEUED',
  'SENDING',
  'ACCEPTED_BY_PROVIDER',
  'SENT',
])

export function isNonFinalWhatsAppStatus(
  deliveryMode: WhatsAppMode,
  status: NotificationStatus,
): boolean {
  return deliveryMode === 'TEST' && NON_FINAL_TEST_STATUSES.has(status)
}
