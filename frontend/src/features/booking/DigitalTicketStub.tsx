import { QRCodeSVG } from 'qrcode.react'
import { Badge, StatusPill } from '../../components/ui/Badge'
import { PosterImage } from '../../features/discovery/PosterImage'
import { formatShowDateAndTime, formatUtcInstant } from '../../lib/date'
import { cn } from '../../lib/classNames'
import type { CustomerTicketResponse } from '../../types'

export interface DigitalTicketStubProps {
  ticket: CustomerTicketResponse
  compact?: boolean
  className?: string
}

export function DigitalTicketStub({
  ticket,
  compact = false,
  className,
}: DigitalTicketStubProps) {
  const { showInfo } = ticket
  const { date, time } = formatShowDateAndTime({
    localDate: showInfo.localDate,
    localTime: showInfo.localTime,
    startAtUtc: showInfo.startAt,
    timezone: showInfo.timezone,
  })

  const isVoided = ticket.ticketStatus === 'VOIDED'
  const isUsed = ticket.ticketStatus === 'USED'
  const showQr =
    ticket.deliveryMode === 'M_TICKET' && !isVoided && Boolean(ticket.qrPayload)
  const isBoxOffice = ticket.deliveryMode === 'BOX_OFFICE_PICKUP' && !isVoided

  const seatsByCategory = new Map<string, string[]>()
  for (const seat of ticket.seats) {
    const list = seatsByCategory.get(seat.seatCategory)
    if (list) list.push(seat.seatNumber)
    else seatsByCategory.set(seat.seatCategory, [seat.seatNumber])
  }

  return (
    <article
      className={cn(
        'print-ticket-surface overflow-hidden rounded-2xl border border-border bg-surface shadow-md',
        className,
      )}
    >
      {/* Poster-Derived Gradient Movie Header */}
      <div className="relative overflow-hidden bg-gradient-to-br from-slate-header via-slate-subnav to-crimson/70 p-5 text-text-inverse">
        {showInfo.posterUrl && (
          <img
            src={showInfo.posterUrl}
            alt=""
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 h-full w-full scale-110 object-cover opacity-15 blur-lg"
          />
        )}
        <div className="relative z-10 flex gap-3.5">
          <div className="w-16 shrink-0">
            <PosterImage
              src={showInfo.posterUrl}
              title={showInfo.movieTitle}
              className="rounded-lg ring-1 ring-white/20"
            />
          </div>
          <div className="min-w-0 flex-1 space-y-1">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <h2 className="font-display text-base font-extrabold leading-tight sm:text-lg">
                {showInfo.movieTitle}
              </h2>
              <StatusPill status={ticket.ticketStatus} />
            </div>
            <p className="text-xs text-text-inverse/80">
              {[showInfo.certification, showInfo.formatCode, showInfo.languageName]
                .filter(Boolean)
                .join(' · ')}
            </p>
            <p className="text-xs font-medium text-text-inverse/90">
              {showInfo.theaterName} · {showInfo.screenName}
            </p>
            <p className="text-xs text-text-inverse/80">
              {date} · {time}
            </p>
          </div>
        </div>
      </div>

      {/* Seats & Delivery Banner */}
      <div className="space-y-4 p-5">
        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
          <div>
            <p className="font-semibold text-text-secondary uppercase">Seats</p>
            <div className="mt-1 space-y-0.5">
              {Array.from(seatsByCategory.entries()).map(([category, nums]) => (
                <p key={category} className="text-sm font-extrabold text-text-primary">
                  {category}: {nums.join(', ')}
                </p>
              ))}
            </div>
          </div>
          <div className="text-right">
            <p className="font-semibold text-text-secondary uppercase">Booking Ref</p>
            <p className="mt-1 font-mono text-sm font-bold text-text-primary">
              {ticket.bookingReference}
            </p>
          </div>
        </div>

        {/* Perforated Ticket Divider */}
        <div className="relative my-2 flex items-center" aria-hidden="true">
          <span className="-ml-7 h-5 w-5 rounded-full border border-border bg-canvas" />
          <div className="flex-1 border-t-2 border-dashed border-border-strong" />
          <span className="-mr-7 h-5 w-5 rounded-full border border-border bg-canvas" />
        </div>

        {/* Ticket Delivery Mode Surface */}
        {isVoided && (
          <div
            role="status"
            className="rounded-xl border-2 border-danger/40 bg-danger-bg px-4 py-6 text-center"
          >
            <p className="text-lg font-black tracking-widest text-danger uppercase">
              VOIDED — CANCELLED
            </p>
            <p className="mt-2 text-sm font-semibold text-danger">
              This ticket has been cancelled and is invalid for entry
            </p>
            {ticket.voidedAt && (
              <p className="mt-1 text-xs text-text-secondary">
                Voided at: {formatUtcInstant(ticket.voidedAt, showInfo.timezone)}
              </p>
            )}
          </div>
        )}

        {showQr && ticket.qrPayload && (
          <div className="flex flex-col items-center space-y-3 text-center">
            <div className="inline-flex rounded-2xl border border-border bg-surface p-4 shadow-sm">
              <QRCodeSVG
                value={ticket.qrPayload}
                size={compact ? 180 : 208}
                marginSize={4}
                level="M"
                title="Digital M-Ticket QR Code"
              />
            </div>
            <div>
              <p className="text-xs font-semibold text-text-secondary">Ticket Code</p>
              <p className="font-mono text-sm font-extrabold text-text-primary">
                {ticket.ticketCode}
              </p>
            </div>
            {isUsed && (
              <Badge variant="info">
                USED{ticket.scannedAt ? ` · Scanned ${formatUtcInstant(ticket.scannedAt, showInfo.timezone)}` : ''}
              </Badge>
            )}
            <p className="text-[11px] text-text-secondary">
              Present this QR pass at the auditorium gate for entry scanning.
            </p>
          </div>
        )}

        {isBoxOffice && (
          <div className="rounded-xl border border-border-strong bg-surface-subtle p-5 text-center">
            <Badge variant="neutral">BOX OFFICE PICKUP</Badge>
            <p className="mt-3 text-sm font-bold text-text-primary">
              Box Office Counter Pickup — Present Ticket Code &amp; Valid ID
            </p>
            <p className="mt-3 font-mono text-2xl font-black tracking-wider text-crimson">
              {ticket.ticketCode}
            </p>
            <p className="mt-1 text-xs font-medium text-text-secondary">
              Booking Ref: <span className="font-mono">{ticket.bookingReference}</span>
            </p>
            {isUsed && (
              <div className="mt-3">
                <Badge variant="info">
                  USED{ticket.scannedAt ? ` · Verified ${formatUtcInstant(ticket.scannedAt, showInfo.timezone)}` : ''}
                </Badge>
              </div>
            )}
          </div>
        )}

        <div className="space-y-1.5 rounded-xl border border-warning/30 bg-warning-bg/40 px-3 py-2.5 text-center text-[11px] font-medium text-text-secondary">
          <p className="font-semibold text-text-primary">
            Demo ticket. Stripe test mode, no real money is charged. QR is not a valid admission credential.
          </p>
          {ticket.demoNotice && <p>{ticket.demoNotice}</p>}
        </div>
      </div>
    </article>
  )
}
