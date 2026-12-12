import { useMemo, useState } from 'react'
import { useToast } from '../../app/toast-context'
import { DemoBadge } from '../../components/common/DemoBadge'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Modal } from '../../components/ui/Modal'
import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'

export interface TicketTier {
  id: string
  name: string
  price: number
  perks: string
}

export interface LiveEventItem {
  id: string
  category: 'STANDUP' | 'CONCERT'
  artist: string
  title: string
  venue: string
  cityArea: string
  schedule: string
  image: string
  tiers: TicketTier[]
}

export interface FnbItem {
  id: string
  name: string
  category: 'Popcorn' | 'Snacks' | 'Beverages' | 'Combos'
  portion: string
  price: number
  image: string
}

const STANDUP_EVENTS: LiveEventItem[] = [
  {
    id: 'su-zakir',
    category: 'STANDUP',
    artist: 'Zakir Khan',
    title: 'Zakir Khan — Papa Yaar Tour',
    venue: 'NCPA Tata Theatre',
    cityArea: 'Nariman Point, Mumbai',
    schedule: 'Sat · 7:30 PM',
    image: '/standup/zakir-khan.jpg',
    tiers: [
      { id: 'silver', name: 'Silver Balcony', price: 1499, perks: 'Upper level reserved seating' },
      { id: 'gold', name: 'Gold Orchestra', price: 2499, perks: 'Mid-auditorium clear sightline' },
      { id: 'vip', name: 'VIP Front Row', price: 3999, perks: 'Rows A–C + priority entry' },
    ],
  },
  {
    id: 'su-samay',
    category: 'STANDUP',
    artist: 'Samay Raina',
    title: 'Samay Raina — Still Alive & Unfiltered',
    venue: 'Shanmukhananda Hall',
    cityArea: 'Sion East, Mumbai',
    schedule: 'Sun · 8:00 PM',
    image: '/standup/samay-raina.jpg',
    tiers: [
      { id: 'silver', name: 'Silver', price: 999, perks: 'Standard auditorium seat' },
      { id: 'gold', name: 'Gold', price: 1699, perks: 'Center-aisle seating' },
      { id: 'vip', name: 'VIP Front Pit', price: 2799, perks: 'Front 5 rows + merch badge' },
    ],
  },
  {
    id: 'su-ravi',
    category: 'STANDUP',
    artist: 'Ravi Gupta',
    title: 'Ravi Gupta — Kal Ki Chinta Nahi Karta',
    venue: 'Bal Gandharva Rang Mandir',
    cityArea: 'Bandra West, Mumbai',
    schedule: 'Fri · 8:00 PM',
    image: '/standup/ravi-gupta.jpg',
    tiers: [
      { id: 'silver', name: 'Silver', price: 799, perks: 'Reserved theatre seat' },
      { id: 'gold', name: 'Gold', price: 1299, perks: 'Prime middle row seating' },
      { id: 'vip', name: 'VIP Front Row', price: 1999, perks: 'Front row + priority check-in' },
    ],
  },
  {
    id: 'su-pranit',
    category: 'STANDUP',
    artist: 'Pranit More',
    title: 'Pranit More — Crowd Work Special',
    venue: 'The Habitat Studio',
    cityArea: 'Khar West, Mumbai',
    schedule: 'Sat · 9:30 PM',
    image: '/standup/pranit-more.jpg',
    tiers: [
      { id: 'regular', name: 'Studio Seat', price: 499, perks: 'Intimate comedy club seating' },
      { id: 'front', name: 'Front Table', price: 799, perks: 'Front-row interactive table' },
    ],
  },
  {
    id: 'su-habitat',
    category: 'STANDUP',
    artist: 'Curated Lineup',
    title: 'The Habitat Late Night Stand-up',
    venue: 'The Habitat',
    cityArea: '1st Road, Khar West',
    schedule: 'Thu–Sun · 10:00 PM',
    image: '/standup/the-habitat.jpg',
    tiers: [
      { id: 'entry', name: 'Club Entry', price: 349, perks: 'Unreserved club seating' },
      { id: 'combo', name: 'Entry + Beverage', price: 549, perks: 'Reserved seat + 1 mocktail' },
    ],
  },
  {
    id: 'su-tcc',
    category: 'STANDUP',
    artist: 'Resident Comics',
    title: 'That Comedy Club Showcase',
    venue: 'That Comedy Club',
    cityArea: 'Bandra West / Koramangala',
    schedule: 'Fri–Sun · 7:00 PM',
    image: '/standup/that-comedy-club.jpg',
    tiers: [
      { id: 'entry', name: 'Standard Pass', price: 399, perks: '5 surprise comics lineup' },
      { id: 'vip', name: 'Lounge Table', price: 699, perks: 'Best view table seating' },
    ],
  },
]

const CONCERT_EVENTS: LiveEventItem[] = [
  {
    id: 'con-arijit',
    category: 'CONCERT',
    artist: 'Arijit Singh',
    title: 'Arijit Singh — Live in Concert',
    venue: 'DY Patil Stadium',
    cityArea: 'Nerul, Navi Mumbai',
    schedule: 'Sat · 7:00 PM',
    image: '/concerts/arijit-singh.jpg',
    tiers: [
      { id: 'silver', name: 'Silver Stand', price: 2499, perks: 'Lower bowl stadium seating' },
      { id: 'gold', name: 'Gold Lounge', price: 4999, perks: 'Closer stage deck + lounge' },
      { id: 'fanpit', name: 'Diamond Fan Pit', price: 8999, perks: 'Closest standing zone to stage' },
    ],
  },
  {
    id: 'con-diljit',
    category: 'CONCERT',
    artist: 'Diljit Dosanjh',
    title: 'Diljit Dosanjh — Dil-Luminati Tour',
    venue: 'Mahalaxmi Racecourse',
    cityArea: 'Mahalaxmi, Mumbai',
    schedule: 'Sun · 6:30 PM',
    image: '/concerts/diljit-dosanjh.jpg',
    tiers: [
      { id: 'silver', name: 'Silver Zone', price: 3499, perks: 'General arena standing' },
      { id: 'gold', name: 'Gold Zone', price: 5999, perks: 'Elevated stage-front access' },
      { id: 'fanpit', name: 'Fan Pit VIP', price: 10999, perks: 'Front barrier + dedicated bar' },
    ],
  },
  {
    id: 'con-ed',
    category: 'CONCERT',
    artist: 'Ed Sheeran',
    title: 'Ed Sheeran — Mathematics Tour',
    venue: 'Mahalaxmi Racecourse',
    cityArea: 'Mahalaxmi, Mumbai',
    schedule: 'Sat · 6:00 PM',
    image: '/concerts/ed-sheeran.jpg',
    tiers: [
      { id: 'ga', name: 'General Admission', price: 4500, perks: 'Open lawn standing access' },
      { id: 'south', name: 'South Deck', price: 7500, perks: 'Shaded deck + fast-track gate' },
      { id: 'vip', name: 'Star Lounge VIP', price: 12500, perks: 'Front-of-stage + hospitality' },
    ],
  },
  {
    id: 'con-karan',
    category: 'CONCERT',
    artist: 'Karan Aujla',
    title: 'Karan Aujla — It Was All A Dream',
    venue: 'MMRDA Grounds',
    cityArea: 'BKC, Mumbai',
    schedule: 'Fri · 7:30 PM',
    image: '/concerts/karan-aujla.jpg',
    tiers: [
      { id: 'ga', name: 'GA Standing', price: 2999, perks: 'Main arena access' },
      { id: 'vip', name: 'VIP Standing', price: 5499, perks: 'Priority lane + front deck' },
      { id: 'fanpit', name: 'P-Pop Fan Pit', price: 8499, perks: 'Stagefront barrier access' },
    ],
  },
  {
    id: 'con-shreya',
    category: 'CONCERT',
    artist: 'Shreya Ghoshal',
    title: 'Shreya Ghoshal — All Hearts Tour',
    venue: 'Jio World Garden',
    cityArea: 'BKC, Mumbai',
    schedule: 'Sun · 7:00 PM',
    image: '/concerts/shreya-ghoshal.jpg',
    tiers: [
      { id: 'silver', name: 'Silver Seated', price: 1999, perks: 'Garden chair seating' },
      { id: 'gold', name: 'Gold Seated', price: 3499, perks: 'Mid-garden reserved seating' },
      { id: 'platinum', name: 'Platinum Front', price: 5999, perks: 'Front 10 rows + valet pass' },
    ],
  },
  {
    id: 'con-sunburn',
    category: 'CONCERT',
    artist: 'Sunburn Arena',
    title: 'Sunburn Arena — Electronic Night',
    venue: 'NESCO Center Hall 4',
    cityArea: 'Goregaon East, Mumbai',
    schedule: 'Sat · 5:00 PM',
    image: '/concerts/surnburn-arena.jpg',
    tiers: [
      { id: 'ga', name: 'GA Early Bird', price: 1799, perks: 'Full festival floor access' },
      { id: 'vip', name: 'VIP Elevated', price: 3499, perks: 'Elevated deck + express entry' },
    ],
  },
  {
    id: 'con-midnight',
    category: 'CONCERT',
    artist: 'Indie Collective',
    title: 'Midnight Unplugged Acoustic',
    venue: 'antiSOCIAL',
    cityArea: 'Lower Parel, Mumbai',
    schedule: 'Fri · 9:00 PM',
    image: '/concerts/midnight-unplugged.jpg',
    tiers: [
      { id: 'ga', name: 'Club Pass', price: 799, perks: 'Standing + acoustic showcase' },
      { id: 'cover', name: 'Pass + Cover', price: 1299, perks: 'Entry + ₹500 F&B cover' },
    ],
  },
  {
    id: 'con-sunset',
    category: 'CONCERT',
    artist: 'Chamber Ensemble',
    title: 'Sunset & Strings Live',
    venue: 'Royal Opera House',
    cityArea: 'Girgaon, Mumbai',
    schedule: 'Sun · 6:00 PM',
    image: '/concerts/sunset-strings.jpg',
    tiers: [
      { id: 'balcony', name: 'Grand Balcony', price: 1299, perks: 'Heritage balcony seating' },
      { id: 'stalls', name: 'Royal Stalls', price: 2199, perks: 'Acoustic center stalls' },
    ],
  },
]

const FNB_ITEMS: FnbItem[] = [
  { id: 'fnb-caramel-popcorn', name: 'Caramelized Popcorn', category: 'Popcorn', portion: 'Regular Tub (150g)', price: 240, image: '/fnb/caramelized-popcorn.jpg' },
  { id: 'fnb-salted-popcorn', name: 'Salted Popcorn', category: 'Popcorn', portion: 'Classic Tub (150g)', price: 210, image: '/fnb/salted-popcorn.jpg' },
  { id: 'fnb-family-popcorn', name: 'Family Pack Popcorn', category: 'Popcorn', portion: 'Jumbo Sharing Tub (320g)', price: 390, image: '/fnb/family-pack-popcorn.jpg' },
  { id: 'fnb-coke-popcorn', name: 'Coke + Popcorn Combo', category: 'Combos', portion: 'Salted Popcorn + 500ml Coke', price: 320, image: '/fnb/coke-popcorn-combo.jpg' },
  { id: 'fnb-fries-coke', name: 'Fries + Coke Combo', category: 'Combos', portion: 'Crispy Fries + 500ml Coke', price: 260, image: '/fnb/fries-coke-combo.jpg' },
  { id: 'fnb-cheese-nachos', name: 'Cheese Nachos', category: 'Snacks', portion: 'Jalapeño Cheese & Salsa Dip', price: 220, image: '/fnb/cheese-nachos.jpg' },
  { id: 'fnb-cheese-fries', name: 'Cheese Fries', category: 'Snacks', portion: 'Loaded Cheddar Fries', price: 200, image: '/fnb/cheese-fries.jpg' },
  { id: 'fnb-french-fries', name: 'French Fries', category: 'Snacks', portion: 'Classic Salted (180g)', price: 160, image: '/fnb/french-fries.jpg' },
  { id: 'fnb-paneer-puff', name: 'Paneer Puff', category: 'Snacks', portion: 'Spiced Paneer Pastry', price: 140, image: '/fnb/paneer-puff.jpg' },
  { id: 'fnb-samosa', name: 'Samosa', category: 'Snacks', portion: '2 Pieces + Mint Chutney', price: 120, image: '/fnb/samosa.jpg' },
  { id: 'fnb-veg-puff', name: 'Veg Puff', category: 'Snacks', portion: 'Flaky Masala Veg Puff', price: 110, image: '/fnb/veg-puff.jpg' },
  { id: 'fnb-coca-cola', name: 'Coca-Cola', category: 'Beverages', portion: 'Chilled Fountain 500ml', price: 130, image: '/fnb/coca-cola.jpg' },
  { id: 'fnb-diet-coke', name: 'Diet Coke', category: 'Beverages', portion: 'Zero Sugar Can 330ml', price: 140, image: '/fnb/deit-coke.jpg' },
  { id: 'fnb-thumsup', name: 'Thums Up', category: 'Beverages', portion: 'Chilled 500ml', price: 130, image: '/fnb/thumpsup.jpg' },
  { id: 'fnb-cold-coffee', name: 'Cold Coffee', category: 'Beverages', portion: 'Iced Espresso Blend 350ml', price: 180, image: '/fnb/cold-coffee.jpg' },
  { id: 'fnb-hot-chocolate', name: 'Hot Chocolate', category: 'Beverages', portion: 'Belgian Cocoa 300ml', price: 190, image: '/fnb/hot-chocolate.jpg' },
  { id: 'fnb-monster', name: 'Monster Energy Drink', category: 'Beverages', portion: 'Chilled Can 350ml', price: 175, image: '/fnb/monster-drink.png' },
  { id: 'fnb-cold-drinks', name: 'Other Cold Drinks', category: 'Beverages', portion: 'Sprite / Fanta / Limca 500ml', price: 120, image: '/fnb/other-cold-drinks.jpg' },
]

export function EventsAndFnbSection({ cityName }: { cityName: string }) {
  const { showToast } = useToast()

  const [selectedEvent, setSelectedEvent] = useState<LiveEventItem | null>(null)
  const [selectedTierId, setSelectedTierId] = useState<string>('')
  const [ticketQty, setTicketQty] = useState<number>(2)
  const [confirmedEventRef, setConfirmedEventRef] = useState<string | null>(null)

  const [fnbCategory, setFnbCategory] = useState<'ALL' | FnbItem['category']>('ALL')
  const [cart, setCart] = useState<Record<string, number>>({})

  const openEventBooking = (ev: LiveEventItem) => {
    setSelectedEvent(ev)
    setSelectedTierId(ev.tiers[0]?.id ?? '')
    setTicketQty(2)
    setConfirmedEventRef(null)
  }

  const activeTier = useMemo(() => {
    if (!selectedEvent) return null
    return selectedEvent.tiers.find((t) => t.id === selectedTierId) ?? selectedEvent.tiers[0] ?? null
  }, [selectedEvent, selectedTierId])

  const filteredFnb = useMemo(() => {
    if (fnbCategory === 'ALL') return FNB_ITEMS
    return FNB_ITEMS.filter((item) => item.category === fnbCategory)
  }, [fnbCategory])

  const cartSummary = useMemo(() => {
    let count = 0
    let subtotal = 0
    for (const item of FNB_ITEMS) {
      const q = cart[item.id] ?? 0
      if (q > 0) {
        count += q
        subtotal += q * item.price
      }
    }
    return { count, subtotal }
  }, [cart])

  const updateCart = (id: string, delta: number) => {
    setCart((prev) => {
      const nextQty = Math.max(0, Math.min(10, (prev[id] ?? 0) + delta))
      if (nextQty === 0) {
        const rest = { ...prev }
        delete rest[id]
        return rest
      }
      return { ...prev, [id]: nextQty }
    })
  }

  const renderEventRow = (title: string, badgeLabel: string, items: LiveEventItem[]) => (
    <div className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <h3 className="font-display text-lg font-bold text-text-primary">{title}</h3>
          <Badge variant="neutral">{badgeLabel}</Badge>
        </div>
        <span className="text-xs text-text-secondary">Showing in {cityName} &amp; Tours</span>
      </div>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
        {items.map((ev) => {
          const minPrice = Math.min(...ev.tiers.map((t) => t.price))
          return (
            <Card
              key={ev.id}
              className="group flex flex-col justify-between gap-3 overflow-hidden p-0 transition-all hover:border-crimson/40 hover:shadow-md"
            >
              <div>
                <div className="relative aspect-[16/10] w-full overflow-hidden bg-slate-header">
                  <img
                    src={ev.image}
                    alt={ev.title}
                    loading="lazy"
                    className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                  />
                  <span className="absolute top-2.5 left-2.5 rounded-full bg-black/75 px-2.5 py-0.5 text-[11px] font-semibold text-white backdrop-blur-xs">
                    {ev.schedule}
                  </span>
                </div>
                <div className="space-y-1 p-3.5 pb-0">
                  <p className="text-[11px] font-semibold tracking-wide text-crimson uppercase">
                    {ev.artist}
                  </p>
                  <h4 className="font-display line-clamp-1 text-sm font-bold text-text-primary">
                    {ev.title}
                  </h4>
                  <p className="line-clamp-1 text-xs text-text-secondary">
                    {ev.venue} · {ev.cityArea}
                  </p>
                </div>
              </div>

              <div className="flex items-center justify-between gap-2 border-t border-border/70 px-3.5 py-2.5">
                <div>
                  <span className="block text-[10px] text-text-muted uppercase">Starting at</span>
                  <span className="text-sm font-extrabold text-text-primary">
                    {formatInr(minPrice)}
                  </span>
                </div>
                <Button size="sm" onClick={() => openEventBooking(ev)}>
                  Book Tickets
                </Button>
              </div>
            </Card>
          )
        })}
      </div>
    </div>
  )

  const subtotal = activeTier ? activeTier.price * ticketQty : 0
  const fee = Math.round(subtotal * 0.1)
  const grandTotal = subtotal + fee

  return (
    <>
      <section id="demo-events" aria-label="Live events preview" className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <AppIcon name="partyPopper" size={20} className="text-crimson" />
            <h2 className="font-display text-xl font-bold text-text-primary">
              Live Events &amp; Experiences
            </h2>
            <DemoBadge kind="demo" />
          </div>
          <p className="text-xs text-text-secondary">
            Pick an artist or venue to choose ticket tiers and book demo passes.
          </p>
        </div>

        {renderEventRow('Stand-up Comedy', `${STANDUP_EVENTS.length} Shows`, STANDUP_EVENTS)}
        {renderEventRow('Live Concerts & Music', `${CONCERT_EVENTS.length} Events`, CONCERT_EVENTS)}
      </section>

      <section id="demo-fnb" aria-label="Cinema food and beverages preview" className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <AppIcon name="utensils" size={20} className="text-crimson" />
            <h2 className="font-display text-xl font-bold text-text-primary">
              Cinema Food &amp; Beverages
            </h2>
            <DemoBadge kind="demo" />
          </div>
          <div className="flex flex-wrap gap-1.5">
            {(['ALL', 'Popcorn', 'Combos', 'Snacks', 'Beverages'] as const).map((cat) => (
              <button
                key={cat}
                type="button"
                onClick={() => setFnbCategory(cat)}
                className={cn(
                  'rounded-full px-3 py-1 text-xs font-semibold transition-colors',
                  fnbCategory === cat
                    ? 'bg-crimson text-white'
                    : 'border border-border bg-surface text-text-secondary hover:text-text-primary',
                )}
              >
                {cat === 'ALL' ? `All (${FNB_ITEMS.length})` : cat}
              </button>
            ))}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6">
          {filteredFnb.map((item) => {
            const qty = cart[item.id] ?? 0
            return (
              <Card
                key={item.id}
                className="flex flex-col justify-between gap-2.5 overflow-hidden p-0"
              >
                <div>
                  <div className="aspect-square w-full overflow-hidden bg-surface-subtle">
                    <img
                      src={item.image}
                      alt={item.name}
                      loading="lazy"
                      className="h-full w-full object-cover"
                    />
                  </div>
                  <div className="space-y-0.5 p-2.5 pb-0">
                    <span className="text-[10px] font-semibold text-crimson uppercase">
                      {item.category}
                    </span>
                    <h3 className="line-clamp-1 text-xs font-bold text-text-primary">
                      {item.name}
                    </h3>
                    <p className="line-clamp-1 text-[11px] text-text-secondary">{item.portion}</p>
                  </div>
                </div>

                <div className="flex items-center justify-between gap-1.5 px-2.5 pb-2.5">
                  <span className="text-xs font-extrabold text-text-primary">
                    {formatInr(item.price)}
                  </span>
                  {qty === 0 ? (
                    <button
                      type="button"
                      onClick={() => updateCart(item.id, 1)}
                      className="rounded-lg border border-crimson/40 bg-crimson-soft px-2.5 py-1 text-[11px] font-bold text-crimson transition hover:bg-crimson hover:text-white"
                    >
                      + Add
                    </button>
                  ) : (
                    <div className="inline-flex items-center gap-1.5 rounded-lg bg-crimson px-2 py-0.5 text-xs font-bold text-white">
                      <button
                        type="button"
                        aria-label={`Remove one ${item.name}`}
                        onClick={() => updateCart(item.id, -1)}
                        className="px-1 hover:opacity-80"
                      >
                        −
                      </button>
                      <span>{qty}</span>
                      <button
                        type="button"
                        aria-label={`Add one ${item.name}`}
                        onClick={() => updateCart(item.id, 1)}
                        className="px-1 hover:opacity-80"
                      >
                        +
                      </button>
                    </div>
                  )}
                </div>
              </Card>
            )
          })}
        </div>

        {cartSummary.count > 0 && (
          <Card className="flex flex-wrap items-center justify-between gap-3 border-crimson/40 bg-crimson-soft/40">
            <div>
              <p className="text-sm font-bold text-text-primary">
                {cartSummary.count} {cartSummary.count === 1 ? 'item' : 'items'} in F&amp;B Pre-Order Tray ·{' '}
                {formatInr(cartSummary.subtotal)}
              </p>
              <p className="text-xs text-text-secondary">
                Ready for counter pickup at your selected cinema.
              </p>
            </div>
            <div className="flex items-center gap-2">
              <Button variant="secondary" size="sm" onClick={() => setCart({})}>
                Clear
              </Button>
              <Button
                size="sm"
                onClick={() => {
                  showToast({
                    title: `F&B pre-order confirmed (${formatInr(cartSummary.subtotal)})`,
                    description: 'Demo pre-order saved for cinema counter pickup.',
                    variant: 'success',
                  })
                  setCart({})
                }}
              >
                Confirm Pre-Order
              </Button>
            </div>
          </Card>
        )}
      </section>

      <Modal
        open={Boolean(selectedEvent)}
        onClose={() => setSelectedEvent(null)}
        title={selectedEvent ? selectedEvent.title : 'Book Tickets'}
      >
        {selectedEvent && (
          <div className="space-y-4">
            <div className="flex gap-3">
              <img
                src={selectedEvent.image}
                alt={selectedEvent.title}
                className="h-20 w-28 shrink-0 rounded-xl object-cover"
              />
              <div className="min-w-0 space-y-1 text-xs">
                <p className="font-bold text-crimson uppercase">{selectedEvent.artist}</p>
                <p className="font-semibold text-text-primary">
                  {selectedEvent.venue} · {selectedEvent.cityArea}
                </p>
                <p className="text-text-secondary">{selectedEvent.schedule}</p>
              </div>
            </div>

            {confirmedEventRef ? (
              <div className="space-y-3 rounded-2xl border border-seat-available/40 bg-seat-available/10 p-4 text-sm">
                <p className="font-bold text-text-primary">
                  Demo Event Pass Confirmed ({confirmedEventRef})
                </p>
                <p className="text-xs text-text-secondary">
                  {ticketQty} × {activeTier?.name} · Total Paid (Demo): {formatInr(grandTotal)}
                </p>
                <Button className="w-full" onClick={() => setSelectedEvent(null)}>
                  Done
                </Button>
              </div>
            ) : (
              <>
                <div className="space-y-2">
                  <p className="text-xs font-bold text-text-secondary uppercase">
                    Select Ticket Tier
                  </p>
                  <div className="space-y-2">
                    {selectedEvent.tiers.map((tier) => {
                      const active = activeTier?.id === tier.id
                      return (
                        <button
                          key={tier.id}
                          type="button"
                          onClick={() => setSelectedTierId(tier.id)}
                          className={cn(
                            'flex w-full items-center justify-between rounded-xl border p-3 text-left transition-colors',
                            active
                              ? 'border-crimson bg-crimson-soft/40'
                              : 'border-border bg-surface hover:border-border-strong',
                          )}
                        >
                          <div>
                            <p className="text-sm font-bold text-text-primary">{tier.name}</p>
                            <p className="text-xs text-text-secondary">{tier.perks}</p>
                          </div>
                          <span className="text-sm font-extrabold text-text-primary">
                            {formatInr(tier.price)}
                          </span>
                        </button>
                      )
                    })}
                  </div>
                </div>

                <div className="flex items-center justify-between rounded-xl border border-border bg-surface-subtle px-3.5 py-2.5">
                  <span className="text-xs font-semibold text-text-primary">Tickets</span>
                  <div className="flex items-center gap-3">
                    <button
                      type="button"
                      aria-label="Decrease ticket quantity"
                      onClick={() => setTicketQty((q) => Math.max(1, q - 1))}
                      className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-border bg-surface font-bold text-text-primary"
                    >
                      −
                    </button>
                    <span className="w-4 text-center text-sm font-bold text-text-primary">
                      {ticketQty}
                    </span>
                    <button
                      type="button"
                      aria-label="Increase ticket quantity"
                      onClick={() => setTicketQty((q) => Math.min(6, q + 1))}
                      className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-border bg-surface font-bold text-text-primary"
                    >
                      +
                    </button>
                  </div>
                </div>

                <div className="space-y-1 border-t border-border pt-3 text-xs text-text-secondary">
                  <div className="flex justify-between">
                    <span>
                      Tickets ({ticketQty} × {formatInr(activeTier?.price ?? 0)})
                    </span>
                    <span>{formatInr(subtotal)}</span>
                  </div>
                  <div className="flex justify-between">
                    <span>Convenience Fee (10% Demo)</span>
                    <span>{formatInr(fee)}</span>
                  </div>
                  <div className="flex justify-between pt-1 text-sm font-extrabold text-text-primary">
                    <span>Total Payable</span>
                    <span>{formatInr(grandTotal)}</span>
                  </div>
                </div>

                <Button
                  size="lg"
                  className="w-full"
                  onClick={() => {
                    const ref = `CP-EVT-${Math.random().toString(36).slice(2, 7).toUpperCase()}`
                    setConfirmedEventRef(ref)
                    showToast({
                      title: `Booked ${ticketQty} × ${activeTier?.name} (${selectedEvent.artist})`,
                      description: `Demo Pass ${ref} · Total ${formatInr(grandTotal)}`,
                      variant: 'success',
                    })
                  }}
                >
                  Confirm Demo Booking · {formatInr(grandTotal)}
                </Button>
              </>
            )}
          </div>
        )}
      </Modal>
    </>
  )
}
