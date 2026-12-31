import { type FormEvent, useCallback, useState } from 'react'
import { Link } from 'react-router-dom'
import { getPublicOffers, validateCoupon } from '../../api'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { useAsync } from '../../hooks/useAsync'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatInr } from '../../lib/money'
import type { ApiError, CouponPublicDto } from '../../types'

export interface AppliedCouponPreview {
  code: string
  discountAmount: number
  finalTotal: number
  message: string
}

export interface CouponBoxProps {
  bookingId: number
  appliedCoupon: AppliedCouponPreview | null
  onApplied: (coupon: AppliedCouponPreview) => void
  onRemoved: () => void
  onHoldExpired?: () => void
  disabled?: boolean
}

function mapCouponErrorMessage(err: ApiError): string {
  switch (err.code) {
    case 'COUPON_EXPIRED':
      return 'Coupon expired'
    case 'COUPON_MIN_ORDER_NOT_MET':
      return err.detail || 'Minimum order requirement not met'
    case 'COUPON_LIMIT_REACHED':
    case 'COUPON_USER_LIMIT_REACHED':
      return err.detail || 'Coupon usage limit reached'
    case 'COUPON_NOT_FOUND':
      return 'Invalid coupon code'
    case 'COUPON_INACTIVE':
    case 'COUPON_NOT_APPLICABLE':
      return err.detail || 'Coupon is not applicable'
    default:
      return err.detail || 'Unable to apply coupon'
  }
}

export function CouponBox({
  bookingId,
  appliedCoupon,
  onApplied,
  onRemoved,
  onHoldExpired,
  disabled = false,
}: CouponBoxProps) {
  const [expanded, setExpanded] = useState(true)
  const [codeInput, setCodeInput] = useState(appliedCoupon?.code ?? '')
  const [validating, setValidating] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  const loadOffers = useCallback((signal: AbortSignal) => getPublicOffers(signal), [])
  const { data: offers, loading: offersLoading } = useAsync<CouponPublicDto[]>(loadOffers, [])

  const applyCode = async (rawCode: string) => {
    const clean = rawCode.trim().toUpperCase()
    if (!clean) {
      setErrorMsg('Enter a promo code to apply.')
      return
    }
    setValidating(true)
    setErrorMsg(null)
    try {
      const res = await validateCoupon({ bookingId, code: clean })
      setCodeInput(res.code)
      onApplied({
        code: res.code,
        discountAmount: res.discountAmount,
        finalTotal: res.finalTotal,
        message: res.message,
      })
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.code === 'HOLD_EXPIRED') {
        onHoldExpired?.()
      }
      setErrorMsg(mapCouponErrorMessage(apiErr))
    } finally {
      setValidating(false)
    }
  }

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    void applyCode(codeInput)
  }

  return (
    <Card className="min-w-0 overflow-hidden">
      <div className="flex items-center justify-between gap-3">
        <button
          type="button"
          aria-expanded={expanded}
          onClick={() => setExpanded((prev) => !prev)}
          className="flex flex-1 items-center justify-between text-left"
        >
          <span className="text-base font-bold text-text-primary">
            Apply Offers / Promo Code
          </span>
          <span aria-hidden="true" className="text-sm font-bold text-text-muted">
            {expanded ? '−' : '+'}
          </span>
        </button>
        <Link
          to="/offers"
          target="_blank"
          rel="noopener noreferrer"
          className="text-xs font-semibold text-crimson hover:underline"
        >
          View all offers
        </Link>
      </div>

      {expanded && (
        <div className="mt-4 space-y-4">
          {appliedCoupon ? (
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-seat-available/30 bg-success-bg px-3 py-2.5 text-sm text-success">
              <div>
                <p className="font-bold">
                  Applied: -{formatInr(appliedCoupon.discountAmount)} ({appliedCoupon.code})
                </p>
                <p className="text-xs">
                  Preview discount — coupon redemption is confirmed at payment.
                </p>
              </div>
              <Button
                variant="secondary"
                size="sm"
                disabled={disabled}
                onClick={() => {
                  setCodeInput('')
                  setErrorMsg(null)
                  onRemoved()
                }}
              >
                Remove Coupon
              </Button>
            </div>
          ) : (
            <form onSubmit={handleSubmit} className="flex flex-col gap-2 sm:flex-row">
              <Input
                value={codeInput}
                onChange={(e) => setCodeInput(e.target.value.toUpperCase())}
                placeholder="Enter promo code (e.g. WELCOME20)"
                aria-label="Promo code"
                disabled={disabled || validating}
                invalid={Boolean(errorMsg)}
              />
              <Button
                type="submit"
                loading={validating}
                disabled={disabled}
                className="shrink-0"
              >
                Apply
              </Button>
            </form>
          )}

          {errorMsg && (
            <p role="alert" className="text-xs font-medium text-danger">
              {errorMsg}
            </p>
          )}

          <div>
            <p className="mb-2 text-xs font-semibold text-text-secondary uppercase">
              Eligible Offers
            </p>
            {offersLoading ? (
              <p className="text-xs text-text-muted">Loading active offers…</p>
            ) : !offers || offers.length === 0 ? (
              <p className="text-xs text-text-secondary">No promo offers currently active</p>
            ) : (
              <div className="no-scrollbar flex max-w-full gap-2 overflow-x-auto pb-1">
                {offers.map((offer) => (
                  <div
                    key={offer.id}
                    className="flex min-w-52 shrink-0 flex-col justify-between rounded-xl border border-border bg-surface-subtle p-3"
                  >
                    <div>
                      <div className="flex items-center justify-between gap-2">
                        <Badge variant="crimson">{offer.code}</Badge>
                        <span className="text-[11px] font-semibold text-text-secondary">
                          {offer.discountDescription}
                        </span>
                      </div>
                      <p className="mt-1.5 line-clamp-2 text-xs text-text-secondary">
                        {offer.description}
                      </p>
                      <p className="mt-1 text-[11px] text-text-muted">
                        Min order {formatInr(offer.minOrderAmount)}
                      </p>
                    </div>
                    <Button
                      variant="secondary"
                      size="sm"
                      disabled={disabled || validating}
                      onClick={() => void applyCode(offer.code)}
                      className="mt-2.5 w-full"
                    >
                      Tap to Apply
                    </Button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </Card>
  )
}
