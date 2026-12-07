import { Card } from '../../components/ui/Card'
import { formatInr } from '../../lib/money'

export interface PriceBreakdownCardProps {
  ticketSubtotal: number
  convenienceFee: number
  discountAmount: number
  totalPrice: number
  couponCode?: string | null
  seatCount?: number
  className?: string
}

export function PriceBreakdownCard({
  ticketSubtotal,
  convenienceFee,
  discountAmount,
  totalPrice,
  couponCode,
  seatCount,
  className,
}: PriceBreakdownCardProps) {
  return (
    <Card className={className}>
      <h2 className="text-base font-bold text-text-primary">Price Breakdown</h2>
      <dl className="mt-4 space-y-3 text-sm">
        <div className="flex items-center justify-between gap-3">
          <dt className="text-text-secondary">
            Ticket Subtotal{seatCount ? ` (${seatCount} ${seatCount === 1 ? 'seat' : 'seats'})` : ''}
          </dt>
          <dd className="font-semibold text-text-primary tabular-nums">
            {formatInr(ticketSubtotal)}
          </dd>
        </div>

        <div className="flex items-start justify-between gap-3">
          <dt className="text-text-secondary">
            <span className="block font-medium text-text-primary">Convenience Fee</span>
            <span className="block text-xs text-text-muted">
              CinePulse demo rule: 10% of ticket_subtotal rounded HALF_UP, max ₹150.00/booking
            </span>
          </dt>
          <dd className="shrink-0 font-semibold text-text-primary tabular-nums">
            {formatInr(convenienceFee)}
          </dd>
        </div>

        {discountAmount > 0 && (
          <div className="flex items-center justify-between gap-3 text-success">
            <dt className="font-medium">
              Coupon Discount{couponCode ? ` (${couponCode})` : ''}
            </dt>
            <dd className="font-semibold tabular-nums">−{formatInr(discountAmount)}</dd>
          </div>
        )}

        <div className="flex items-center justify-between gap-3 border-t border-border pt-3 text-base font-extrabold text-text-primary">
          <dt>Order Total</dt>
          <dd className="tabular-nums">{formatInr(totalPrice)}</dd>
        </div>
      </dl>
    </Card>
  )
}
