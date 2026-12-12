import { useCallback, useState } from 'react'
import { Link } from 'react-router-dom'
import { createSupportTicket, listMySupportTickets } from '../../api'
import { useAuth } from '../../app/auth-context'
import { useToast } from '../../app/toast-context'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import { TmdbAttribution } from '../../components/common/TmdbAttribution'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { formatUtcInstant } from '../../lib/date'
import type { SupportTicketCategory, SupportTicketDto } from '../../types'

interface FaqItem {
  id: string
  category: string
  question: string
  answer: string
}

const FAQ_ITEMS: readonly FaqItem[] = [
  {
    id: 'demo-payments',
    category: 'Demo Payments',
    question: 'Does CinePulse charge real money or store card/UPI credentials?',
    answer:
      'No. CinePulse operates strictly in PAYMENT_MODE=MOCK using MockPaymentProvider (MOCK_GATEWAY). No real money is ever charged, and card numbers, CVVs, banking passwords, or UPI PINs are never collected.',
  },
  {
    id: 'whatsapp-modes',
    category: 'WhatsApp Test Setup',
    question: 'How do WhatsApp confirmations work in MOCK vs TEST mode?',
    answer:
      'In MOCK mode, confirmations render as in-app demo previews without calling Meta. In TEST mode, external messages are dispatched via Meta WhatsApp Cloud API only when WHATSAPP_TEST_ENABLED is active on the server, you have explicitly opted in with an E.164 WhatsApp number on your Profile, and your number is OTP-verified in the developer sandbox.',
  },
  {
    id: 'cancellation-refunds',
    category: '2h Cancellation & Mock Refunds',
    question: 'When can I cancel a confirmed booking and receive a simulated refund?',
    answer:
      'Confirmed bookings with an un-scanned ACTIVE ticket at venues allowing cancellation can be cancelled self-service before the configured 2-hour pre-showtime cutoff. Paid bookings receive an atomic full simulated refund (MOCK), while 100%-coupon zero-amount bookings cancel cleanly without creating a positive refund row.',
  },
  {
    id: 'm-ticket-entry',
    category: 'M-Ticket QR Entry',
    question: 'How do M-Ticket QR passes and Box Office Pickup tickets work?',
    answer:
      'M-Ticket bookings generate an HMAC-SHA256 signed QR code inside My Bookings (shown only while ACTIVE/USED). Box Office Pickup bookings display a human-readable Ticket Code and Booking Reference for counter collection without a QR code. Cancelled bookings transition to VOIDED and never display a scannable QR.',
  },
]

export function HelpPage() {
  const { status: authStatus } = useAuth()
  const { showToast } = useToast()
  const [openId, setOpenId] = useState<string | null>(FAQ_ITEMS[0].id)
  const [category, setCategory] = useState<SupportTicketCategory>('BOOKING')
  const [subject, setSubject] = useState('')
  const [message, setMessage] = useState('')
  const [submitting, setSubmitting] = useState(false)

  const loadMyTickets = useCallback(
    async (signal: AbortSignal) => {
      if (authStatus !== 'authenticated') return []
      return listMySupportTickets(signal)
    },
    [authStatus],
  )
  const { data: myTickets, refetch: refetchTickets } = useAsync<SupportTicketDto[]>(
    loadMyTickets,
    [authStatus],
  )

  const handleSubmitTicket = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!subject.trim() || !message.trim()) return
    setSubmitting(true)
    try {
      const created = await createSupportTicket({
        category,
        subject: subject.trim(),
        message: message.trim(),
      })
      showToast({ title: `Support ticket ${created.ticketRef} submitted`, variant: 'success' })
      setSubject('')
      setMessage('')
      refetchTickets()
    } catch {
      showToast({ title: 'Could not submit support ticket', variant: 'danger' })
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold text-text-primary">Help &amp; Support</h1>
          <p className="text-sm text-text-secondary">
            Answers covering demo payments, WhatsApp delivery modes, cancellation rules, and digital tickets.
          </p>
        </div>
        <Link
          to="/bookings"
          className="inline-flex h-10 items-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
        >
          Go to My Bookings
        </Link>
      </div>

      <div className="space-y-3">
        {FAQ_ITEMS.map((item) => {
          const isOpen = openId === item.id
          const panelId = `faq-panel-${item.id}`
          const btnId = `faq-btn-${item.id}`
          return (
            <Card key={item.id} className="p-0 overflow-hidden">
              <h2>
                <button
                  id={btnId}
                  type="button"
                  aria-expanded={isOpen}
                  aria-controls={panelId}
                  onClick={() => setOpenId(isOpen ? null : item.id)}
                  className={cn(
                    'flex w-full items-center justify-between gap-3 px-5 py-4 text-left transition-colors hover:bg-surface-subtle',
                    isOpen && 'border-b border-border',
                  )}
                >
                  <div>
                    <span className="block text-[11px] font-bold tracking-wide text-crimson uppercase">
                      {item.category}
                    </span>
                    <span className="mt-0.5 block text-sm font-bold text-text-primary">
                      {item.question}
                    </span>
                  </div>
                  <span aria-hidden="true" className="text-lg font-bold text-text-secondary">
                    {isOpen ? '−' : '+'}
                  </span>
                </button>
              </h2>
              {isOpen && (
                <div
                  id={panelId}
                  role="region"
                  aria-labelledby={btnId}
                  className="px-5 py-4 text-sm leading-relaxed text-text-secondary"
                >
                  {item.answer}
                </div>
              )}
            </Card>
          )
        })}
      </div>

      {/* Contact Support & Ticket Tracker */}
      <Card className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="font-display text-lg font-bold text-text-primary">Contact Support</h2>
            <p className="text-xs text-text-secondary">
              Create a support ticket for booking, demo payment, or account assistance.
            </p>
          </div>
          {authStatus !== 'authenticated' && (
            <Link
              to="/login"
              className="inline-flex h-9 items-center rounded-xl bg-crimson px-4 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Sign In to Submit Ticket
            </Link>
          )}
        </div>

        {authStatus === 'authenticated' && (
          <form onSubmit={(e) => void handleSubmitTicket(e)} className="space-y-3">
            <div className="grid gap-3 sm:grid-cols-3">
              <div className="space-y-1">
                <label htmlFor="support-category" className="text-xs font-semibold text-text-primary">
                  Category
                </label>
                <Select
                  id="support-category"
                  aria-label="Support ticket category"
                  value={category}
                  onChange={(e) => setCategory(e.target.value as SupportTicketCategory)}
                >
                  <option value="BOOKING">Booking</option>
                  <option value="PAYMENT_DEMO">Payment (Demo)</option>
                  <option value="CANCELLATION">Cancellation</option>
                  <option value="ACCOUNT">Account</option>
                  <option value="OTHER">Other</option>
                </Select>
              </div>
              <div className="space-y-1 sm:col-span-2">
                <label htmlFor="support-subject" className="text-xs font-semibold text-text-primary">
                  Subject
                </label>
                <Input
                  id="support-subject"
                  value={subject}
                  onChange={(e) => setSubject(e.target.value)}
                  placeholder="Brief summary of your question"
                  required
                />
              </div>
            </div>
            <div className="space-y-1">
              <label htmlFor="support-message" className="text-xs font-semibold text-text-primary">
                Message
              </label>
              <textarea
                id="support-message"
                rows={3}
                value={message}
                onChange={(e) => setMessage(e.target.value)}
                required
                className="w-full rounded-xl border border-border bg-surface p-3 text-sm text-text-primary"
                placeholder="Describe your booking reference or issue..."
              />
            </div>
            <Button type="submit" loading={submitting}>
              Submit Support Ticket
            </Button>
          </form>
        )}

        {authStatus === 'authenticated' && myTickets && myTickets.length > 0 && (
          <div className="space-y-2 border-t border-border pt-4">
            <h3 className="text-xs font-bold uppercase tracking-wider text-text-muted">
              My Support Tickets
            </h3>
            <div className="space-y-2">
              {myTickets.map((t) => (
                <div
                  key={t.id}
                  className="rounded-xl border border-border bg-surface-subtle p-3 text-xs space-y-1"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-mono font-bold text-crimson">{t.ticketRef}</span>
                    <Badge variant={t.status === 'RESOLVED' ? 'success' : 'info'}>{t.status}</Badge>
                  </div>
                  <p className="font-semibold text-text-primary">{t.subject}</p>
                  <p className="text-text-secondary">{t.message}</p>
                  {t.adminReply && (
                    <p className="mt-1 rounded-lg bg-surface p-2 text-text-primary">
                      <span className="font-bold">Support Reply:</span> {t.adminReply}
                    </p>
                  )}
                  <p className="text-[11px] text-text-muted">Updated {formatUtcInstant(t.updatedAt)}</p>
                </div>
              ))}
            </div>
          </div>
        )}
      </Card>

      <Card className="p-4">
        <TmdbAttribution />
      </Card>
    </div>
  )
}

export default HelpPage
