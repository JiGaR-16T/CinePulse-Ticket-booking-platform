import { useCallback, useMemo, useState, type FormEvent } from 'react'
import { listAdminNotifications, retryAdminNotification } from '../../api'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge, type BadgeVariant } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Drawer } from '../../components/ui/Drawer'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import { SkeletonText } from '../../components/ui/Skeleton'
import {
  AdminDataTable,
  AdminFormDialog,
  AdminToolbar,
  KeyValueList,
  StatusBadge,
  formatAdminConflictMessage,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import type {
  AdminNotificationItemDto,
  NotificationChannel,
  NotificationStatus,
  WhatsAppMode,
} from '../../types'

const ALL_STATUSES: NotificationStatus[] = [
  'PENDING',
  'MOCK_GENERATED',
  'QUEUED',
  'SENDING',
  'ACCEPTED_BY_PROVIDER',
  'SENT',
  'DELIVERED',
  'READ',
  'FAILED',
  'DELIVERY_UNKNOWN',
  'SKIPPED_NO_CONSENT',
  'UNAVAILABLE',
]

const STATUS_META: Record<NotificationStatus, { label: string; variant: BadgeVariant }> = {
  PENDING: { label: 'Pending', variant: 'warning' },
  MOCK_GENERATED: { label: 'Mock generated', variant: 'info' },
  QUEUED: { label: 'Queued', variant: 'warning' },
  SENDING: { label: 'Sending', variant: 'warning' },
  ACCEPTED_BY_PROVIDER: { label: 'Accepted by provider', variant: 'info' },
  SENT: { label: 'Sent', variant: 'info' },
  DELIVERED: { label: 'Delivered', variant: 'success' },
  READ: { label: 'Read', variant: 'success' },
  FAILED: { label: 'Failed', variant: 'danger' },
  DELIVERY_UNKNOWN: { label: 'Delivery unknown', variant: 'warning' },
  SKIPPED_NO_CONSENT: { label: 'Skipped (no consent)', variant: 'neutral' },
  UNAVAILABLE: { label: 'Unavailable', variant: 'danger' },
}

function isRetryEligible(row: AdminNotificationItemDto): boolean {
  return (
    row.channel === 'WHATSAPP' &&
    row.deliveryMode !== 'MOCK' &&
    (row.status === 'FAILED' || row.status === 'DELIVERY_UNKNOWN' || row.status === 'UNAVAILABLE')
  )
}

export function AdminNotificationsPage() {
  const { showToast } = useToast()
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { deliveryMode: '', status: '', channel: '', bookingReference: '' },
  })

  const [detailRow, setDetailRow] = useState<AdminNotificationItemDto | null>(null)
  const [retryRow, setRetryRow] = useState<AdminNotificationItemDto | null>(null)
  const [retryReason, setRetryReason] = useState('')
  const [confirmDuplicateRisk, setConfirmDuplicateRisk] = useState(false)
  const [retrying, setRetrying] = useState(false)
  const [retryError, setRetryError] = useState<string | null>(null)

  const notificationsState = useAsync(
    useCallback(
      (signal) =>
        listAdminNotifications(
          {
            deliveryMode: (filters.deliveryMode as WhatsAppMode) || undefined,
            status: (filters.status as NotificationStatus) || undefined,
            bookingReference: filters.bookingReference?.trim() || undefined,
            page,
            size,
          },
          signal,
        ),
      [filters.bookingReference, filters.deliveryMode, filters.status, page, size],
    ),
    [filters.bookingReference, filters.deliveryMode, filters.status, page, size],
  )

  const filteredRows = useMemo(() => {
    const rows = notificationsState.data?.notifications.content ?? []
    const channelFilter = filters.channel as NotificationChannel | ''
    if (!channelFilter) return rows
    return rows.filter((row) => row.channel === channelFilter)
  }, [filters.channel, notificationsState.data?.notifications.content])

  const openRetryModal = (row: AdminNotificationItemDto) => {
    setRetryRow(row)
    setRetryReason('')
    setConfirmDuplicateRisk(false)
    setRetryError(null)
  }

  const handleSubmitRetry = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    if (!retryRow) return
    const trimmedReason = retryReason.trim()
    if (!trimmedReason) {
      setRetryError('An operational retry reason is required.')
      return
    }
    if (retryRow.status === 'DELIVERY_UNKNOWN' && !confirmDuplicateRisk) {
      setRetryError(
        'Check confirmDuplicateRisk before retrying a DELIVERY_UNKNOWN notification.',
      )
      return
    }

    setRetrying(true)
    setRetryError(null)
    try {
      const response = await retryAdminNotification(retryRow.id, {
        reason: trimmedReason,
        ...(retryRow.status === 'DELIVERY_UNKNOWN' ? { confirmDuplicateRisk } : {}),
      })
      showToast({
        title: `Retry queued for #${response.notificationId}`,
        description: `Status: ${STATUS_META[response.status]?.label ?? response.status} · Reserved attempts: ${response.reservedAttemptCount}`,
        variant: 'success',
      })
      setRetryRow(null)
      notificationsState.refetch()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setRetryError(formatAdminConflictMessage(apiErr, 'notification'))
    } finally {
      setRetrying(false)
    }
  }

  const columns: AdminColumn<AdminNotificationItemDto>[] = [
    {
      key: 'id',
      header: 'Notification / Ref',
      sortable: true,
      sortValue: (row) => row.id,
      cell: (row) => (
        <div className="min-w-[165px]">
          <p className="font-mono text-xs font-bold text-text-primary">
            #{row.id} ·{' '}
            {row.bookingReference || (row.bookingId ? `Booking #${row.bookingId}` : 'Account')}
          </p>
          <p className="text-xs text-text-secondary">
            {row.eventType} · {row.channel}
          </p>
          <div className="mt-1 flex flex-wrap gap-1">
            {row.deliveryMode === 'MOCK' ? (
              <Badge variant="info">MOCK - no external send</Badge>
            ) : (
              <Badge variant="neutral">Mode: {row.deliveryMode}</Badge>
            )}
          </div>
        </div>
      ),
    },
    {
      key: 'destination',
      header: 'Recipient & Provider ID',
      sortable: true,
      sortValue: (row) => row.templateName ?? '',
      cell: (row) => (
        <div className="min-w-[165px] text-xs">
          <p className="font-medium text-text-primary">
            {row.destinationMasked || `User #${row.userId}`}
          </p>
          <p className="text-text-muted">Template: {row.templateName || 'In-app'}</p>
          {row.providerMessageId && (
            <p
              className="truncate font-mono text-[11px] text-text-muted"
              title={row.providerMessageId}
            >
              Msg ID: {row.providerMessageId}
            </p>
          )}
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Delivery Status',
      sortable: true,
      sortValue: (row) => row.status,
      cell: (row) => {
        const meta = STATUS_META[row.status] ?? {
          label: row.status,
          variant: 'neutral' as const,
        }
        return (
          <div className="min-w-[175px] space-y-1">
            <StatusBadge label={meta.label} variant={meta.variant} />
            <div className="flex flex-wrap gap-1">
              {row.hasUnmatchedWebhooks && (
                <Badge variant="warning">Unmatched webhook</Badge>
              )}
              {row.leaseExpired && <Badge variant="danger">Lease expired</Badge>}
              {!row.leaseExpired && row.lockedBy && (
                <Badge variant="neutral">Locked: {row.lockedBy}</Badge>
              )}
            </div>
            {row.failureReason && (
              <p className="line-clamp-2 text-[11px] text-danger">{row.failureReason}</p>
            )}
          </div>
        )
      },
    },
    {
      key: 'metrics',
      header: '5 Separated Metrics',
      sortable: true,
      sortValue: (row) => row.reservedAttemptCount,
      cell: (row) => (
        <dl className="grid min-w-[205px] grid-cols-2 gap-x-3 gap-y-0.5 text-[11px]">
          <dt className="text-text-muted">Reserved:</dt>
          <dd className="font-semibold text-text-primary">{row.reservedAttemptCount}</dd>
          <dt className="text-text-muted">Known Outbound:</dt>
          <dd className="font-semibold text-text-primary">{row.knownOutboundAttemptCount}</dd>
          <dt className="text-text-muted">Auto Retries:</dt>
          <dd className="font-semibold text-text-primary">{row.retryCount}</dd>
          <dt className="text-text-muted">Manual Retries:</dt>
          <dd className="font-semibold text-text-primary">{row.manualRetryCount}</dd>
          <dt className="text-text-muted">Webhooks:</dt>
          <dd className="font-semibold text-text-primary">{row.webhookEventCount}</dd>
        </dl>
      ),
    },
    {
      key: 'timing',
      header: 'Updated / Lease',
      sortable: true,
      sortValue: (row) => row.updatedAt,
      cell: (row) => (
        <div className="text-xs text-text-muted">
          <p>Updated: {formatUtcInstant(row.updatedAt)}</p>
          {row.nextRetryAt && <p>Next retry: {formatUtcInstant(row.nextRetryAt)}</p>}
          {row.lockedUntil && <p>Lock until: {formatUtcInstant(row.lockedUntil)}</p>}
        </div>
      ),
    },
  ]

  const config = notificationsState.data?.config
  const unmatchedGlobal = notificationsState.data?.unmatchedGlobalWebhookCount ?? 0
  const pageData = notificationsState.data?.notifications

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">
            Notification &amp; WhatsApp Monitor
          </h1>
          <p className="mt-1 text-sm text-text-secondary">
            Track outbox delivery status, lease safety, webhook correlation, separated attempt counters, and audited WhatsApp retries.
          </p>
        </div>
        <Button variant="secondary" onClick={() => notificationsState.refetch()}>
          Refresh
        </Button>
      </div>

      {notificationsState.loading && !notificationsState.data && (
        <Card>
          <SkeletonText lines={4} />
        </Card>
      )}

      {notificationsState.error && (
        <ErrorState error={notificationsState.error} onRetry={notificationsState.refetch} />
      )}

      {config && (
        <Card className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-sm font-bold uppercase tracking-wide text-text-secondary">
              Server Delivery Configuration (Public Summary)
            </h2>
            {unmatchedGlobal > 0 ? (
              <Badge variant="warning">Unmatched global webhooks: {unmatchedGlobal}</Badge>
            ) : (
              <Badge variant="success">Unmatched global webhooks: 0</Badge>
            )}
          </div>
          <dl className="grid gap-3 text-xs sm:grid-cols-2 lg:grid-cols-5">
            <div className="rounded-lg border border-border bg-canvas/50 px-3 py-2">
              <dt className="text-text-muted">WhatsApp Mode</dt>
              <dd className="mt-0.5 font-bold text-text-primary">{config.whatsappMode}</dd>
            </div>
            <div className="rounded-lg border border-border bg-canvas/50 px-3 py-2">
              <dt className="text-text-muted">Payment Mode</dt>
              <dd className="mt-0.5 font-bold text-text-primary">{config.paymentMode}</dd>
            </div>
            <div className="rounded-lg border border-border bg-canvas/50 px-3 py-2">
              <dt className="text-text-muted">Graph API Version</dt>
              <dd className="mt-0.5 font-bold text-text-primary">{config.graphApiVersion}</dd>
            </div>
            <div className="rounded-lg border border-border bg-canvas/50 px-3 py-2">
              <dt className="text-text-muted">TEST Mode Enabled</dt>
              <dd className="mt-0.5 font-bold text-text-primary">
                {config.testEnabled ? 'Yes' : 'No'}
              </dd>
            </div>
            <div className="rounded-lg border border-border bg-canvas/50 px-3 py-2">
              <dt className="text-text-muted">LIVE Mode Enabled</dt>
              <dd className="mt-0.5 font-bold text-text-primary">
                {config.liveEnabled ? 'Yes' : 'No'}
              </dd>
            </div>
          </dl>
        </Card>
      )}

      <Card className="space-y-2">
        <h2 className="text-xs font-bold uppercase tracking-wide text-text-secondary">
          Separated Metric Definitions
        </h2>
        <div className="grid gap-2 text-xs text-text-secondary sm:grid-cols-2 lg:grid-cols-5">
          <p>
            <strong className="text-text-primary">Reserved:</strong> DB attempt slots claimed prior to calling Meta.
          </p>
          <p>
            <strong className="text-text-primary">Known Outbound:</strong> Attempts with a recorded HTTP or provider result.
          </p>
          <p>
            <strong className="text-text-primary">Auto Retries:</strong> Worker retries scheduled after transient failure or lease recovery.
          </p>
          <p>
            <strong className="text-text-primary">Manual Retries:</strong> Admin retries explicitly triggered with an audit reason.
          </p>
          <p>
            <strong className="text-text-primary">Webhooks:</strong> Forward-only WhatsApp callback events correlated to the notification.
          </p>
        </div>
      </Card>

      <AdminToolbar
        search={filters.bookingReference ?? ''}
        onSearchChange={(val) => setFilter('bookingReference', val)}
        searchPlaceholder="Search booking ref..."
        searchLabel="Booking Reference"
        hasActiveFilters={Boolean(
          filters.deliveryMode || filters.status || filters.channel || filters.bookingReference,
        )}
        onReset={resetFilters}
      >
        <div className="w-36">
          <label
            htmlFor="notif-mode-filter"
            className="mb-1 block text-xs font-semibold text-text-secondary"
          >
            Delivery Mode
          </label>
          <Select
            id="notif-mode-filter"
            value={filters.deliveryMode ?? ''}
            onChange={(e) => setFilter('deliveryMode', e.target.value)}
          >
            <option value="">All modes</option>
            <option value="MOCK">MOCK</option>
            <option value="TEST">TEST</option>
            <option value="LIVE">LIVE</option>
          </Select>
        </div>
        <div className="w-48">
          <label
            htmlFor="notif-status-filter"
            className="mb-1 block text-xs font-semibold text-text-secondary"
          >
            Status
          </label>
          <Select
            id="notif-status-filter"
            value={filters.status ?? ''}
            onChange={(e) => setFilter('status', e.target.value)}
          >
            <option value="">All statuses</option>
            {ALL_STATUSES.map((st) => (
              <option key={st} value={st}>
                {STATUS_META[st].label}
              </option>
            ))}
          </Select>
        </div>
        <div className="w-40">
          <label
            htmlFor="notif-channel-filter"
            className="mb-1 block text-xs font-semibold text-text-secondary"
          >
            Channel
          </label>
          <Select
            id="notif-channel-filter"
            value={filters.channel ?? ''}
            onChange={(e) => setFilter('channel', e.target.value)}
          >
            <option value="">All channels</option>
            <option value="WHATSAPP">WHATSAPP</option>
            <option value="IN_APP">IN_APP</option>
          </Select>
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Notification outbox and WhatsApp delivery monitor"
        rows={filteredRows}
        columns={columns}
        getRowKey={(row) => row.id}
        loading={notificationsState.loading && !notificationsState.data}
        page={pageData?.page ?? page}
        totalPages={pageData?.totalPages ?? 1}
        totalElements={pageData?.totalElements}
        onPageChange={setPage}
        renderActions={(row) => (
          <>
            <Button size="sm" variant="secondary" onClick={() => setDetailRow(row)}>
              Attempts ({row.attempts.length})
            </Button>
            {isRetryEligible(row) && (
              <Button size="sm" variant="primary" onClick={() => openRetryModal(row)}>
                Retry
              </Button>
            )}
          </>
        )}
      />

      <Drawer
        open={detailRow !== null}
        onClose={() => setDetailRow(null)}
        side="right"
        title={detailRow ? `Notification #${detailRow.id} Details` : 'Notification Details'}
      >
        {detailRow && (
          <div className="space-y-4">
            <div className="flex flex-wrap gap-2">
              <StatusBadge
                label={STATUS_META[detailRow.status]?.label ?? detailRow.status}
                variant={STATUS_META[detailRow.status]?.variant ?? 'neutral'}
              />
              {detailRow.deliveryMode === 'MOCK' && (
                <Badge variant="info">MOCK - no external send</Badge>
              )}
              {detailRow.hasUnmatchedWebhooks && (
                <Badge variant="warning">Unmatched webhook</Badge>
              )}
              {detailRow.leaseExpired && <Badge variant="danger">Lease expired</Badge>}
            </div>

            <KeyValueList
              items={[
                { label: 'Event Type', value: detailRow.eventType },
                { label: 'Channel', value: detailRow.channel },
                { label: 'Delivery Mode', value: detailRow.deliveryMode },
                { label: 'Booking Ref', value: detailRow.bookingReference || '—' },
                { label: 'Destination', value: detailRow.destinationMasked || '—' },
                { label: 'Template', value: detailRow.templateName || '—' },
                {
                  label: 'Provider Msg ID',
                  value: detailRow.providerMessageId ? (
                    <span className="font-mono text-xs">{detailRow.providerMessageId}</span>
                  ) : (
                    '—'
                  ),
                },
                { label: 'Reserved Attempts', value: detailRow.reservedAttemptCount },
                { label: 'Known Outbound Attempts', value: detailRow.knownOutboundAttemptCount },
                { label: 'Auto Retries', value: detailRow.retryCount },
                { label: 'Manual Retries', value: detailRow.manualRetryCount },
                { label: 'Webhook Events', value: detailRow.webhookEventCount },
                { label: 'Locked By', value: detailRow.lockedBy || 'Unlocked' },
                { label: 'Locked Until', value: formatUtcInstant(detailRow.lockedUntil) },
                { label: 'Lease Expired', value: detailRow.leaseExpired ? 'Yes' : 'No' },
                { label: 'Auto Retry Safe', value: detailRow.autoRetrySafe ? 'Yes' : 'No' },
                {
                  label: 'Admin Intervention',
                  value: detailRow.requiresAdminIntervention ? 'Required' : 'No',
                },
                { label: 'Failure Reason', value: detailRow.failureReason || '—' },
              ]}
            />

            {detailRow.lastProviderResponse && (
              <div className="space-y-1 rounded-lg border border-border bg-surface-subtle p-3 text-xs">
                <p className="font-semibold text-text-primary">Last Provider Response</p>
                <p className="text-text-secondary">
                  HTTP {detailRow.lastProviderResponse.httpStatus ?? '—'} ·{' '}
                  {detailRow.lastProviderResponse.providerStatus ?? '—'}
                </p>
                {detailRow.lastProviderResponse.errorCode && (
                  <p className="text-danger">
                    {detailRow.lastProviderResponse.errorCode}:{' '}
                    {detailRow.lastProviderResponse.errorDetail}
                  </p>
                )}
              </div>
            )}

            <div className="space-y-2">
              <p className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                Delivery Attempts ({detailRow.attempts.length})
              </p>
              {detailRow.attempts.length === 0 ? (
                <p className="text-xs text-text-muted">No outbound attempts recorded.</p>
              ) : (
                <div className="space-y-2">
                  {detailRow.attempts.map((attempt) => (
                    <div
                      key={attempt.id}
                      className="rounded-lg border border-border bg-canvas/50 p-2.5 text-xs"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-semibold text-text-primary">
                          Attempt #{attempt.attemptNumber} ({attempt.deliveryMode})
                        </span>
                        <span className="text-text-muted">
                          HTTP {attempt.httpStatus ?? '—'}
                        </span>
                      </div>
                      <p className="mt-1 text-text-secondary">
                        Status: {attempt.providerStatus || '—'} ·{' '}
                        {formatUtcInstant(attempt.attemptedAt)}
                      </p>
                      {attempt.providerMessageId && (
                        <p className="mt-0.5 truncate font-mono text-[11px] text-text-muted">
                          {attempt.providerMessageId}
                        </p>
                      )}
                      {(attempt.errorCode || attempt.errorDetail) && (
                        <p className="mt-1 text-danger">
                          {attempt.errorCode} {attempt.errorDetail}
                        </p>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}
      </Drawer>

      <AdminFormDialog
        open={retryRow !== null}
        onClose={() => setRetryRow(null)}
        onSubmit={handleSubmitRetry}
        title={retryRow ? `Retry Notification #${retryRow.id}` : 'Retry Notification'}
        submitLabel="Trigger Manual Retry"
        submitting={retrying}
        error={retryError}
      >
        {retryRow && (
          <div className="space-y-4">
            <div className="rounded-lg border border-info/30 bg-info-bg px-3 py-2 text-xs text-text-primary">
              <p className="font-semibold text-info">Audited WhatsApp manual retry</p>
              <p className="mt-0.5 text-text-secondary">
                Re-queues {retryRow.eventType} (
                {STATUS_META[retryRow.status]?.label ?? retryRow.status}) for{' '}
                {retryRow.destinationMasked || `User #${retryRow.userId}`}.
              </p>
            </div>

            {retryRow.status === 'DELIVERY_UNKNOWN' && (
              <div className="space-y-2 rounded-lg border border-warning/40 bg-warning-bg p-3 text-xs">
                <p className="font-semibold text-warning">
                  Duplicate Delivery Warning (DELIVERY_UNKNOWN)
                </p>
                <p className="text-text-secondary">
                  A prior outbound request did not return a conclusive provider acknowledgement. Retrying may send a duplicate WhatsApp message to the customer.
                </p>
                <label className="flex items-start gap-2 font-medium text-text-primary">
                  <input
                    type="checkbox"
                    checked={confirmDuplicateRisk}
                    onChange={(e) => setConfirmDuplicateRisk(e.target.checked)}
                    className="mt-0.5 h-4 w-4 rounded border-border accent-crimson"
                  />
                  <span>
                    Confirm duplicate risk (confirmDuplicateRisk): proceed with retry anyway
                  </span>
                </label>
              </div>
            )}

            <FormField label="Retry Reason (required, audited)" htmlFor="notif-retry-reason" required>
              <Input
                id="notif-retry-reason"
                value={retryReason}
                onChange={(e) => setRetryReason(e.target.value)}
                placeholder="e.g. Meta transient timeout recovered; customer requested resend"
                required
              />
            </FormField>
          </div>
        )}
      </AdminFormDialog>
    </div>
  )
}

export default AdminNotificationsPage
