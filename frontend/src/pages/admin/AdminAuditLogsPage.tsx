import { useCallback, useMemo, useState } from 'react'
import { listAdminAuditLogs } from '../../api'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Drawer } from '../../components/ui/Drawer'
import { Input } from '../../components/ui/Input'
import {
  AdminDataTable,
  AdminToolbar,
  JsonSafeText,
  KeyValueList,
  useAdminList,
  type AdminColumn,
} from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import type { AuditLogDto } from '../../types'

export function AdminAuditLogsPage() {
  const { filters, page, size, setFilter, setPage, resetFilters } = useAdminList({
    defaults: { actorUserId: '', entityType: '', from: '', to: '' },
  })
  const [actionFilter, setActionFilter] = useState('')
  const [selectedLog, setSelectedLog] = useState<AuditLogDto | null>(null)

  const logsState = useAsync(
    useCallback(
      (signal) => {
        const parsedActorId = filters.actorUserId
          ? Number.parseInt(filters.actorUserId, 10)
          : Number.NaN
        return listAdminAuditLogs(
          {
            actorUserId:
              Number.isFinite(parsedActorId) && parsedActorId > 0 ? parsedActorId : undefined,
            entityType: filters.entityType?.trim() || undefined,
            from: filters.from || undefined,
            to: filters.to || undefined,
            page,
            size,
          },
          signal,
        )
      },
      [filters.actorUserId, filters.entityType, filters.from, filters.to, page, size],
    ),
    [filters.actorUserId, filters.entityType, filters.from, filters.to, page, size],
  )

  const filteredRows = useMemo(() => {
    const rows = logsState.data?.content ?? []
    const needle = actionFilter.trim().toLowerCase()
    if (!needle) return rows
    return rows.filter((row) => row.action.toLowerCase().includes(needle))
  }, [actionFilter, logsState.data?.content])

  const columns: AdminColumn<AuditLogDto>[] = [
    {
      key: 'timestamp',
      header: 'Timestamp (UTC)',
      sortable: true,
      sortValue: (row) => row.createdAt,
      cell: (row) => (
        <span className="whitespace-nowrap font-mono text-xs text-text-secondary">
          {formatUtcInstant(row.createdAt, 'UTC')}
        </span>
      ),
    },
    {
      key: 'action',
      header: 'Action',
      sortable: true,
      sortValue: (row) => row.action,
      cell: (row) => <Badge variant="neutral">{row.action}</Badge>,
    },
    {
      key: 'entity',
      header: 'Entity',
      cell: (row) => (
        <span className="font-mono text-xs text-text-primary">
          {row.entityType}
          {row.entityId !== null ? ` #${row.entityId}` : ''}
        </span>
      ),
    },
    {
      key: 'actor',
      header: 'Actor',
      cell: (row) => (
        <span className="text-xs text-text-secondary">
          {row.actorEmail ? `${row.actorEmail} (#${row.actorUserId})` : 'System / Webhook'}
        </span>
      ),
    },
    {
      key: 'details',
      header: 'Sanitized Details',
      cell: (row) => (
        <div className="max-w-xs truncate text-xs text-text-secondary">
          <JsonSafeText value={row.details} />
        </div>
      ),
    },
  ]

  const hasActiveFilters = Boolean(
    filters.actorUserId || filters.entityType || filters.from || filters.to || actionFilter,
  )

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">Audit Logs</h1>
          <p className="text-sm text-text-secondary">
            Chronological, append-only audit trail (secrets &amp; lease tokens automatically
            redacted server-side; read-only)
          </p>
        </div>
        <Badge variant="neutral">Append-Only · Read-Only</Badge>
      </div>

      <AdminToolbar
        search={actionFilter}
        onSearchChange={setActionFilter}
        searchPlaceholder="Filter loaded actions (e.g. ADMIN_)…"
        searchLabel="Action Filter"
        hasActiveFilters={hasActiveFilters}
        onReset={() => {
          setActionFilter('')
          resetFilters()
        }}
      >
        <div className="w-full sm:w-28">
          <label htmlFor="audit-actor-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Actor User ID
          </label>
          <Input
            id="audit-actor-filter"
            type="number"
            min={1}
            placeholder="Any"
            value={filters.actorUserId ?? ''}
            onChange={(e) => setFilter('actorUserId', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-40">
          <label htmlFor="audit-entity-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            Entity Type
          </label>
          <Input
            id="audit-entity-filter"
            placeholder="e.g. BOOKING, COUPON"
            value={filters.entityType ?? ''}
            onChange={(e) => setFilter('entityType', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="audit-from-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            From Date
          </label>
          <Input
            id="audit-from-filter"
            type="date"
            value={filters.from ?? ''}
            onChange={(e) => setFilter('from', e.target.value)}
          />
        </div>

        <div className="w-full sm:w-36">
          <label htmlFor="audit-to-filter" className="mb-1 block text-xs font-semibold text-text-secondary">
            To Date
          </label>
          <Input
            id="audit-to-filter"
            type="date"
            value={filters.to ?? ''}
            onChange={(e) => setFilter('to', e.target.value)}
          />
        </div>
      </AdminToolbar>

      <AdminDataTable
        caption="Append-only system and administrator audit logs"
        columns={columns}
        rows={filteredRows}
        getRowKey={(row) => row.id}
        loading={logsState.loading}
        error={logsState.error}
        onRetry={logsState.refetch}
        page={logsState.data?.page ?? page}
        totalPages={logsState.data?.totalPages ?? 1}
        totalElements={logsState.data?.totalElements}
        onPageChange={setPage}
        onRowClick={(row) => setSelectedLog(row)}
        renderActions={(row) => (
          <Button size="sm" variant="ghost" onClick={() => setSelectedLog(row)}>
            View JSON
          </Button>
        )}
      />

      <Drawer
        open={Boolean(selectedLog)}
        onClose={() => setSelectedLog(null)}
        title={selectedLog ? `Audit Log #${selectedLog.id}` : 'Audit Entry'}
        side="right"
      >
        {selectedLog && (
          <div className="space-y-4">
            <KeyValueList
              columns={1}
              items={[
                { label: 'Action', value: selectedLog.action },
                {
                  label: 'Entity',
                  value: `${selectedLog.entityType}${selectedLog.entityId !== null ? ` #${selectedLog.entityId}` : ''}`,
                },
                {
                  label: 'Actor',
                  value: selectedLog.actorEmail
                    ? `${selectedLog.actorEmail} (#${selectedLog.actorUserId})`
                    : 'System / External Webhook',
                },
                { label: 'Created (UTC)', value: formatUtcInstant(selectedLog.createdAt, 'UTC') },
                ...(selectedLog.providerMessageId
                  ? [{ label: 'Provider Message ID', value: selectedLog.providerMessageId }]
                  : []),
                ...(selectedLog.webhookStatus
                  ? [{ label: 'Webhook Status', value: selectedLog.webhookStatus }]
                  : []),
                ...(selectedLog.bizOpaqueRef
                  ? [{ label: 'Biz Opaque Ref', value: selectedLog.bizOpaqueRef }]
                  : []),
              ]}
            />

            <div className="space-y-1.5">
              <p className="text-xs font-bold uppercase tracking-wide text-text-secondary">
                Sanitized JSON Details
              </p>
              <div className="rounded-lg border border-border bg-canvas/60 p-3">
                <JsonSafeText value={selectedLog.details} preformatted />
              </div>
            </div>
          </div>
        )}
      </Drawer>
    </div>
  )
}

export default AdminAuditLogsPage
