import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { getMyNotifications, markNotificationRead } from '../../api'
import { useNotificationSync } from '../../app/notification-sync'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { Pagination } from '../../components/ui/Pagination'
import { Skeleton } from '../../components/ui/Skeleton'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import {
  NOTIFICATION_STATUS_META,
  WHATSAPP_MOCK_BUBBLE_COPY,
} from '../../lib/notificationMeta'
import type {
  NotificationChannel,
  NotificationDto,
  PageResponse,
} from '../../types'

type ChannelFilter = 'ALL' | NotificationChannel

const CHANNEL_TABS: ReadonlyArray<{ id: ChannelFilter; label: string }> = [
  { id: 'ALL', label: 'All' },
  { id: 'WHATSAPP', label: 'WhatsApp Confirmations' },
  { id: 'IN_APP', label: 'Booking & Refunds' },
]

export function NotificationsPage() {
  const { showToast } = useToast()
  const { unreadCount, decrementUnreadCount, setUnreadCount } = useNotificationSync()

  const [channelFilter, setChannelFilter] = useState<ChannelFilter>('ALL')
  const [bookingIdInput, setBookingIdInput] = useState('')
  const [page, setPage] = useState(0)
  const [markingId, setMarkingId] = useState<number | null>(null)
  const [readOverrides, setReadOverrides] = useState<Record<number, boolean>>({})

  const parsedBookingFilter = Number.parseInt(bookingIdInput.trim(), 10)
  const validBookingFilter =
    Number.isInteger(parsedBookingFilter) && parsedBookingFilter > 0
      ? parsedBookingFilter
      : undefined

  const loadNotifications = useCallback(
    (signal: AbortSignal) =>
      getMyNotifications(
        {
          channel: channelFilter === 'ALL' ? undefined : channelFilter,
          bookingId: validBookingFilter,
          page,
          size: 20,
        },
        signal,
      ),
    [channelFilter, validBookingFilter, page],
  )

  const {
    data: notificationsPage,
    error,
    loading,
    refetch,
  } = useAsync<PageResponse<NotificationDto>>(loadNotifications, [
    channelFilter,
    validBookingFilter,
    page,
  ])

  // Keep shared navbar badge synchronized with IN_APP unread count whenever full/IN_APP page loads cleanly
  useEffect(() => {
    if (!notificationsPage || validBookingFilter !== undefined || page !== 0) return
    if (channelFilter === 'IN_APP' || channelFilter === 'ALL') {
      const visibleInAppUnread = notificationsPage.content.filter(
        (n) => n.channel === 'IN_APP' && !(readOverrides[n.id] ?? n.inAppRead),
      ).length
      if (channelFilter === 'IN_APP' || notificationsPage.last) {
        setUnreadCount(visibleInAppUnread)
      }
    }
  }, [notificationsPage, channelFilter, validBookingFilter, page, readOverrides, setUnreadCount])

  const handleMarkRead = async (item: NotificationDto) => {
    if (item.channel !== 'IN_APP' || (readOverrides[item.id] ?? item.inAppRead)) return
    setMarkingId(item.id)
    try {
      await markNotificationRead(item.id)
      setReadOverrides((prev) => ({ ...prev, [item.id]: true }))
      decrementUnreadCount()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({
        title: 'Unable to mark notification read',
        description: apiErr.detail,
        variant: 'danger',
        requestId: apiErr.requestId,
      })
    } finally {
      setMarkingId(null)
    }
  }

  return (
    <div className="mx-auto max-w-3xl space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <h1 className="text-2xl font-extrabold text-text-primary">Notifications</h1>
          <Badge variant={unreadCount > 0 ? 'crimson' : 'neutral'}>
            {unreadCount} unread
          </Badge>
        </div>

        <div className="w-48">
          <Input
            type="number"
            min={1}
            value={bookingIdInput}
            onChange={(e) => {
              setBookingIdInput(e.target.value)
              setPage(0)
            }}
            placeholder="Filter by Booking ID"
            aria-label="Filter by Booking ID"
          />
        </div>
      </div>

      <div className="flex flex-wrap gap-2" role="tablist" aria-label="Notification filter tabs">
        {CHANNEL_TABS.map((tab) => {
          const active = channelFilter === tab.id
          return (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => {
                setChannelFilter(tab.id)
                setPage(0)
              }}
              className={cn(
                'rounded-full border px-3.5 py-1.5 text-xs font-semibold transition-colors',
                active
                  ? 'border-crimson bg-crimson text-text-inverse'
                  : 'border-border-strong bg-surface text-text-primary hover:border-crimson',
              )}
            >
              {tab.label}
            </button>
          )
        })}
      </div>

      {loading && !notificationsPage ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 5 }).map((_, idx) => (
            <Skeleton key={idx} className="h-28 rounded-xl" />
          ))}
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load notifications"
          error={error}
          onRetry={refetch}
        />
      ) : !notificationsPage || notificationsPage.content.length === 0 ? (
        <EmptyState
          title="No notifications yet — book your first demo ticket!"
          description="Confirmations, refunds, and WhatsApp previews appear here automatically."
          action={
            <Link
              to="/movies"
              className="inline-flex h-10 items-center rounded-lg bg-crimson px-5 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Explore Movies
            </Link>
          }
        />
      ) : (
        <div className="space-y-3">
          {notificationsPage.content.map((item) => {
            const isRead = readOverrides[item.id] ?? item.inAppRead
            const isMockWhatsApp =
              item.channel === 'WHATSAPP' && item.deliveryMode === 'MOCK'
            const statusMeta = NOTIFICATION_STATUS_META[item.status]
            const isUnreadInApp = item.channel === 'IN_APP' && !isRead

            return (
              <Card
                key={item.id}
                className={cn(
                  'space-y-3',
                  isUnreadInApp && 'border-l-4 border-l-crimson',
                )}
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge variant={item.channel === 'WHATSAPP' ? 'success' : 'neutral'}>
                      {item.channel === 'WHATSAPP'
                        ? isMockWhatsApp
                          ? 'MOCK PREVIEW'
                          : 'WHATSAPP TEST'
                        : 'IN-APP'}
                    </Badge>
                    <h2 className="text-sm font-bold text-text-primary">
                      {item.eventType.replaceAll('_', ' ')}
                    </h2>
                  </div>

                  <div className="flex items-center gap-2">
                    <Badge variant={statusMeta.variant}>{statusMeta.label}</Badge>
                    <span className="text-[11px] text-text-muted">
                      {formatUtcInstant(item.createdAt)}
                    </span>
                  </div>
                </div>

                {item.channel === 'WHATSAPP' ? (
                  <div className="rounded-xl border border-seat-available/25 bg-success-bg/45 p-3">
                    {isMockWhatsApp && (
                      <p className="mb-1 text-[11px] font-bold text-success uppercase">
                        {WHATSAPP_MOCK_BUBBLE_COPY}
                      </p>
                    )}
                    <p className="whitespace-pre-wrap text-xs leading-relaxed text-text-primary">
                      {item.renderedMessage}
                    </p>
                  </div>
                ) : (
                  <p className="whitespace-pre-wrap text-sm text-text-secondary">
                    {item.renderedMessage}
                  </p>
                )}

                {item.failureReason && (
                  <p className="text-xs text-danger">Note: {item.failureReason}</p>
                )}

                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border pt-2.5">
                  <div className="flex flex-wrap gap-2">
                    {item.bookingId !== null && (
                      <>
                        <Link
                          to={`/bookings/${item.bookingId}/ticket`}
                          className="inline-flex h-8 items-center rounded-lg bg-crimson px-3 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
                        >
                          View Digital Ticket
                        </Link>
                        <Link
                          to={`/bookings/${item.bookingId}`}
                          className="inline-flex h-8 items-center rounded-lg border border-border-strong bg-surface px-3 text-xs font-semibold text-text-primary hover:bg-surface-subtle"
                        >
                          View Booking Details
                        </Link>
                      </>
                    )}
                  </div>

                  {isUnreadInApp && (
                    <Button
                      variant="secondary"
                      size="sm"
                      loading={markingId === item.id}
                      onClick={() => void handleMarkRead(item)}
                    >
                      Mark as Read
                    </Button>
                  )}
                </div>
              </Card>
            )
          })}

          {notificationsPage.totalPages > 1 && (
            <Pagination
              page={notificationsPage.page}
              totalPages={notificationsPage.totalPages}
              onPageChange={setPage}
            />
          )}
        </div>
      )}
    </div>
  )
}

export default NotificationsPage
