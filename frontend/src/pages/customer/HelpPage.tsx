import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Card } from '../../components/ui/Card'
import { TmdbAttribution } from '../../components/common/TmdbAttribution'
import { cn } from '../../lib/classNames'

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
  const [openId, setOpenId] = useState<string | null>(FAQ_ITEMS[0].id)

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

      <Card className="p-4">
        <TmdbAttribution />
      </Card>
    </div>
  )
}

export default HelpPage
