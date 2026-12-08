import { useCallback, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { getPublicOffers } from '../../api'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { formatUtcInstant } from '../../lib/date'
import { formatInr } from '../../lib/money'
import type { CouponPublicDto, DiscountType } from '../../types'

type OfferFilter = 'ALL' | DiscountType

const OFFER_FILTERS: ReadonlyArray<{ id: OfferFilter; label: string }> = [
  { id: 'ALL', label: 'All Offers' },
  { id: 'PERCENTAGE', label: 'Percentage Off' },
  { id: 'FLAT', label: 'Flat Discount' },
]

export function OffersPage() {
  const { showToast } = useToast()
  const [filterType, setFilterType] = useState<OfferFilter>('ALL')
  const [search, setSearch] = useState('')
  const [selectedOffer, setSelectedOffer] = useState<CouponPublicDto | null>(null)

  const loadOffers = useCallback((signal: AbortSignal) => getPublicOffers(signal), [])
  const {
    data: offers,
    error,
    loading,
    refetch,
  } = useAsync<CouponPublicDto[]>(loadOffers, [])

  const filteredOffers = useMemo(() => {
    const q = search.trim().toLowerCase()
    return (offers ?? []).filter((offer) => {
      if (filterType !== 'ALL' && offer.discountType !== filterType) {
        return false
      }
      if (
        q &&
        !offer.code.toLowerCase().includes(q) &&
        !offer.description.toLowerCase().includes(q)
      ) {
        return false
      }
      return true
    })
  }, [offers, filterType, search])

  const handleCopyCode = async (code: string) => {
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(code)
      } else {
        const helper = document.createElement('textarea')
        helper.value = code
        helper.setAttribute('readonly', 'true')
        helper.style.position = 'fixed'
        helper.style.opacity = '0'
        document.body.appendChild(helper)
        helper.select()
        document.execCommand('copy')
        document.body.removeChild(helper)
      }
      showToast({ title: `Code ${code} copied`, variant: 'success' })
    } catch {
      showToast({
        title: `Promo code: ${code}`,
        description: 'Copy this code and apply it during checkout.',
        variant: 'info',
      })
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold text-text-primary">Offers Directory</h1>
          <p className="text-sm text-text-secondary">
            Copy a promo code and apply it during Booking Summary checkout.
          </p>
        </div>
        <Link
          to="/movies"
          className="inline-flex h-10 items-center rounded-lg bg-crimson px-4 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
        >
          Browse Movies to Book
        </Link>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="group" aria-label="Filter offers by discount type">
          {OFFER_FILTERS.map((f) => {
            const active = filterType === f.id
            return (
              <button
                key={f.id}
                type="button"
                aria-pressed={active}
                onClick={() => setFilterType(f.id)}
                className={cn(
                  'rounded-full border px-3.5 py-1.5 text-xs font-semibold transition-colors',
                  active
                    ? 'border-crimson bg-crimson text-text-inverse'
                    : 'border-border-strong bg-surface text-text-primary hover:border-crimson',
                )}
              >
                {f.label}
              </button>
            )
          })}
        </div>

        <div className="w-full sm:w-64">
          <Input
            type="search"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search promo code..."
            aria-label="Search offers"
          />
        </div>
      </div>

      {loading && !offers ? (
        <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3" aria-busy="true">
          {Array.from({ length: 6 }).map((_, idx) => (
            <Skeleton key={idx} className="h-44 rounded-xl" />
          ))}
        </div>
      ) : error ? (
        <ErrorState title="Unable to load active offers" error={error} onRetry={refetch} />
      ) : filteredOffers.length === 0 ? (
        <EmptyState
          title="No active offers right now — check back soon!"
          description="Try clearing your search or browse movies now showing."
          action={
            <Link
              to="/movies"
              className="inline-flex h-10 items-center rounded-lg bg-crimson px-5 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Browse Movies
            </Link>
          }
        />
      ) : (
        <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
          {filteredOffers.map((offer) => (
            <Card key={offer.id} className="flex flex-col justify-between gap-4">
              <div className="space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <Badge variant="crimson">{offer.discountDescription}</Badge>
                  <span className="rounded-md border border-dashed border-border-strong bg-surface-subtle px-2.5 py-0.5 font-mono text-xs font-bold text-text-primary">
                    {offer.code}
                  </span>
                </div>
                <p className="text-sm font-medium text-text-primary">{offer.description}</p>
                <div className="space-y-0.5 text-xs text-text-secondary">
                  <p>Min order {formatInr(offer.minOrderAmount)}</p>
                  <p>Valid till {formatUtcInstant(offer.validUntil, 'Asia/Kolkata')}</p>
                </div>
              </div>

              <div className="flex gap-2">
                <Button
                  variant="secondary"
                  size="sm"
                  className="flex-1"
                  onClick={() => void handleCopyCode(offer.code)}
                >
                  Copy Code
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => setSelectedOffer(offer)}
                >
                  Details
                </Button>
              </div>
            </Card>
          ))}
        </div>
      )}

      <Modal
        open={Boolean(selectedOffer)}
        onClose={() => setSelectedOffer(null)}
        title={selectedOffer ? `Offer: ${selectedOffer.code}` : 'Offer Details'}
        size="md"
      >
        {selectedOffer && (
          <div className="space-y-4 text-sm">
            <div className="flex items-center justify-between gap-2">
              <Badge variant="crimson">{selectedOffer.discountDescription}</Badge>
              <span className="rounded-md border border-dashed border-border-strong bg-surface-subtle px-2.5 py-0.5 font-mono text-xs font-bold text-text-primary">
                {selectedOffer.code}
              </span>
            </div>
            <p className="text-text-primary">{selectedOffer.description}</p>
            <div className="space-y-1 rounded-xl border border-border bg-surface-subtle p-3 text-xs text-text-secondary">
              <p>
                <span className="font-semibold text-text-primary">Minimum Order:</span>{' '}
                {formatInr(selectedOffer.minOrderAmount)}
              </p>
              <p>
                <span className="font-semibold text-text-primary">Valid Until:</span>{' '}
                {formatUtcInstant(selectedOffer.validUntil, 'Asia/Kolkata')}
              </p>
              <p>
                <span className="font-semibold text-text-primary">How to apply:</span> Enter this
                code on the Booking Summary checkout page before simulated payment.
              </p>
            </div>
            <div className="flex flex-wrap gap-2">
              <Button
                variant="primary"
                size="sm"
                onClick={() => void handleCopyCode(selectedOffer.code)}
              >
                Copy {selectedOffer.code}
              </Button>
              <Link
                to="/movies"
                onClick={() => setSelectedOffer(null)}
                className="inline-flex h-9 items-center rounded-lg border border-border-strong px-3 text-xs font-semibold text-text-primary hover:bg-surface-subtle"
              >
                Browse Movies ›
              </Link>
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}

export default OffersPage
