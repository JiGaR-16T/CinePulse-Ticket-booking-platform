import { useCallback, useState } from 'react'
import { listAdminSupportTickets, updateAdminSupportTicket } from '../../api'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Modal } from '../../components/ui/Modal'
import { Select } from '../../components/ui/Select'
import { Spinner } from '../../components/ui/Spinner'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import type { SupportTicketDto, SupportTicketStatus } from '../../types'

export function AdminSupportPage() {
  const { showToast } = useToast()
  const [statusFilter, setStatusFilter] = useState('')
  const [selected, setSelected] = useState<SupportTicketDto | null>(null)
  const [nextStatus, setNextStatus] = useState<SupportTicketStatus>('RESOLVED')
  const [replyText, setReplyText] = useState('')
  const [saving, setSaving] = useState(false)

  const loadTickets = useCallback(
    (signal: AbortSignal) => listAdminSupportTickets(statusFilter || undefined, signal),
    [statusFilter],
  )
  const { data, error, loading, refetch } = useAsync<SupportTicketDto[]>(loadTickets, [statusFilter])

  const handleSave = async () => {
    if (!selected) return
    setSaving(true)
    try {
      await updateAdminSupportTicket(selected.id, {
        status: nextStatus,
        adminReply: replyText,
      })
      showToast({ title: `Ticket ${selected.ticketRef} updated`, variant: 'success' })
      setSelected(null)
      refetch()
    } catch {
      showToast({ title: 'Failed to update support ticket', variant: 'danger' })
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-display text-2xl font-extrabold text-text-primary">Support Tickets</h1>
          <p className="text-sm text-text-secondary">
            Review and respond to customer Help &amp; Support requests.
          </p>
        </div>
        <div className="w-48">
          <Select
            aria-label="Filter support tickets by status"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
          >
            <option value="">All Statuses</option>
            <option value="OPEN">OPEN</option>
            <option value="IN_PROGRESS">IN_PROGRESS</option>
            <option value="RESOLVED">RESOLVED</option>
            <option value="CLOSED">CLOSED</option>
          </Select>
        </div>
      </div>

      {loading ? (
        <div className="flex justify-center py-12"><Spinner /></div>
      ) : error ? (
        <ErrorState title="Failed to load support tickets" error={error} onRetry={refetch} />
      ) : !data || data.length === 0 ? (
        <EmptyState title="No support tickets found" description="Customer tickets appear here when submitted from Help & Support." />
      ) : (
        <div className="space-y-3">
          {data.map((ticket) => (
            <Card key={ticket.id} className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
              <div className="space-y-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono text-xs font-bold text-crimson">{ticket.ticketRef}</span>
                  <Badge variant={ticket.status === 'RESOLVED' ? 'success' : ticket.status === 'OPEN' ? 'warning' : 'info'}>
                    {ticket.status}
                  </Badge>
                  <Badge variant="neutral">{ticket.category}</Badge>
                  <span className="text-xs text-text-muted">{ticket.userEmail}</span>
                </div>
                <h2 className="font-semibold text-text-primary">{ticket.subject}</h2>
                <p className="text-xs text-text-secondary">{ticket.message}</p>
                {ticket.adminReply && (
                  <p className="rounded-lg border border-border bg-surface-subtle px-3 py-2 text-xs text-text-primary">
                    <span className="font-bold">Admin reply:</span> {ticket.adminReply}
                  </p>
                )}
                <p className="text-[11px] text-text-muted">Created {formatUtcInstant(ticket.createdAt)}</p>
              </div>
              <Button
                size="sm"
                variant="secondary"
                onClick={() => {
                  setSelected(ticket)
                  setNextStatus((ticket.status as SupportTicketStatus) || 'RESOLVED')
                  setReplyText(ticket.adminReply ?? '')
                }}
              >
                Respond / Update
              </Button>
            </Card>
          ))}
        </div>
      )}

      <Modal
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={selected ? `Update ${selected.ticketRef}` : 'Update Ticket'}
      >
        {selected && (
          <div className="space-y-4">
            <div className="space-y-1">
              <label htmlFor="admin-ticket-status" className="text-xs font-semibold text-text-primary">
                Status
              </label>
              <Select
                id="admin-ticket-status"
                value={nextStatus}
                onChange={(e) => setNextStatus(e.target.value as SupportTicketStatus)}
              >
                <option value="OPEN">OPEN</option>
                <option value="IN_PROGRESS">IN_PROGRESS</option>
                <option value="RESOLVED">RESOLVED</option>
                <option value="CLOSED">CLOSED</option>
              </Select>
            </div>
            <div className="space-y-1.5">
              <label htmlFor="admin-reply" className="text-xs font-semibold text-text-primary">
                Admin Reply
              </label>
              <textarea
                id="admin-reply"
                rows={4}
                value={replyText}
                onChange={(e) => setReplyText(e.target.value)}
                className="w-full rounded-xl border border-border bg-surface p-3 text-sm text-text-primary"
                placeholder="Write a helpful response..."
              />
            </div>
            <div className="flex justify-end gap-2">
              <Button variant="secondary" onClick={() => setSelected(null)}>Cancel</Button>
              <Button loading={saving} onClick={() => void handleSave()}>Save Reply</Button>
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}

export default AdminSupportPage
