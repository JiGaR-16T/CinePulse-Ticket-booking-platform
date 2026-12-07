import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import { formatUtcInstant } from '../../lib/date'
import {
  NOTIFICATION_STATUS_META,
  WHATSAPP_FAILURE_INFO_COPY,
  WHATSAPP_MOCK_BADGE_COPY,
} from '../../lib/notificationMeta'
import type { NotificationDto } from '../../types'

export interface WhatsAppConfirmationCardProps {
  notification: NotificationDto | null
  polling?: boolean
}

export function WhatsAppConfirmationCard({
  notification,
  polling = false,
}: WhatsAppConfirmationCardProps) {
  if (!notification) {
    return (
      <Card>
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-base font-bold text-text-primary">WhatsApp Confirmation</h2>
          <Badge variant="neutral">In-App Ready</Badge>
        </div>
        <p className="mt-2 text-sm text-text-secondary">
          Your booking confirmation and digital pass are securely saved in My Bookings and
          In-App Notifications.
        </p>
      </Card>
    )
  }

  const meta = NOTIFICATION_STATUS_META[notification.status]
  const isMockPreview =
    notification.deliveryMode === 'MOCK' || notification.status === 'MOCK_GENERATED'
  const isFailedOrUnknown =
    notification.status === 'FAILED' || notification.status === 'DELIVERY_UNKNOWN'

  return (
    <Card>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <h2 className="text-base font-bold text-text-primary">WhatsApp Confirmation</h2>
          {polling && (
            <span className="text-xs font-medium text-text-secondary">
              Checking status…
            </span>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {isMockPreview ? (
            <Badge variant="info">{WHATSAPP_MOCK_BADGE_COPY}</Badge>
          ) : (
            <Badge variant={meta.variant}>{meta.label}</Badge>
          )}
        </div>
      </div>

      <p className="mt-1.5 text-xs text-text-secondary">{meta.description}</p>

      {isFailedOrUnknown && (
        <div
          role="status"
          className="mt-3 rounded-lg border border-seat-filling-fast/35 bg-warning-bg px-3 py-2 text-xs font-medium text-warning"
        >
          <p className="font-bold">Booking Confirmed — Digital Ticket Ready</p>
          <p className="mt-0.5">{WHATSAPP_FAILURE_INFO_COPY}</p>
          {notification.failureReason && (
            <p className="mt-1 text-[11px]">Detail: {notification.failureReason}</p>
          )}
        </div>
      )}

      {notification.renderedMessage && (
        <div className="mt-3 rounded-xl border border-seat-available/25 bg-success-bg/50 p-3.5">
          <p className="mb-1.5 text-[11px] font-bold tracking-wide text-success uppercase">
            {isMockPreview
              ? WHATSAPP_MOCK_BADGE_COPY
              : `WhatsApp Message (${notification.deliveryMode})`}
          </p>
          <p className="whitespace-pre-wrap text-xs leading-relaxed text-text-primary">
            {notification.renderedMessage}
          </p>
        </div>
      )}

      <div className="mt-3 flex flex-wrap gap-4 text-[11px] text-text-muted">
        <span>Mode: {notification.deliveryMode}</span>
        <span>Created: {formatUtcInstant(notification.createdAt)}</span>
        {notification.sentAt && <span>Sent: {formatUtcInstant(notification.sentAt)}</span>}
        {notification.deliveredAt && (
          <span>Delivered: {formatUtcInstant(notification.deliveredAt)}</span>
        )}
      </div>
    </Card>
  )
}
