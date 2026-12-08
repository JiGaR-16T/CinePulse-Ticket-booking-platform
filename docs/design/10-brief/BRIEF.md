# CinePulse Design Language Brief (Phase 2A)

**Sources:** 4 reference screenshots archived in `docs/design/references/` (`ref-01-homepage.jpg` through `ref-04-ticket.jpg`).

---

## 1. Reference Image Analysis

### `ref-01-homepage.jpg` — Homepage Experience
- **Layout Structure:** Full-bleed edge-to-edge hero backdrop with overlaid title, metadata, and CTA; overlapping horizontal `"Trending This Week"` poster strip at the hero bottom edge; 3-column `"Coming Soon"` cards with countdowns and `Remind Me` actions; asymmetric 4-panel `"Editorial / Curated"` poster collage with vertical rotated titles.
- **Navigation Pattern:** Minimal translucent top header layered over the hero image.
- **Color Mood:** Deep obsidian/midnight `#090D16`–`#0F172A` with high-contrast white typography and crisp crimson/coral primary CTAs.
- **Typography Feel:** Bold geometric display headlines (`Outfit`) paired with clean sans-serif metadata (`Plus Jakarta Sans`).
- **Imagery & Motion Cues:** Widescreen movie backdrops with directional gradient scrims (`rgba(9,13,22,0.92)` -> transparent) so text remains legible; smooth carousel slide transitions.

### `ref-02-cards.jpg` — Interactive Movie Cards & Quick View
- **Layout Structure:** Compact vertical `2:3` poster grid with expandable/modal Quick View showing backdrop, synopsis, cast row, and action bar; clean dark-and-light card variants.
- **Card Styles:** Rounded `16px` corners, subtle ambient glow on hover, top-left certification pill, bottom rating strip, hover action overlay (`Quick View`, `Watchlist` bookmark, `Watch Trailer`).
- **Motion Cues:** Poster `1.04x` scale on hover, backdrop crossfade, animated bookmark toggle, distinct visual badges for `Now Showing`, `Coming Soon`, and `Ended`.

### `ref-03-seatmap.jpg` — Seat Selection Experience
- **Layout Structure:** Centered auditorium canvas with a curved, softly glowing top cinema screen, grouped tier rows (`Regular`, `Premium`, `Recliner`, `VIP`) with aisle gaps, clear 5-state legend (`Available`, `Selected`, `Booked`, `Held`, `Accessible`), and a sticky bottom summary bar with hold countdown & total price.
- **Color Mood:** Dark theatre-room canvas (`#0B101B`) so luminous emerald/crimson/amber seat states stand out unmistakably.
- **Ergonomics:** Minimum `44px` touch targets on mobile, horizontal/pinch pan container, hover/focus tooltip showing seat label, tier, and price.

### `ref-04-ticket.jpg` — Digital Ticket & Booking Confirmation
- **Layout Structure:** Vertical boarding-pass / perforated stub card with poster-derived gradient header, movie/venue/showtime metadata, seat chips, dashed tear-off notch divider, high-contrast white-padded QR block, and `Download / Print / Share` action bar.
- **Trust & Demo Clarity:** Prominent simulation disclaimer (`"Demo ticket. Mock payment. QR is not a valid admission credential."`).

---

## 2. Combined Design Language Brief
- **Visual Identity:** *Midnight Cinema Hybrid* — Deep obsidian surfaces (`#090D16` / `#111827`) with high-contrast ivory text (`#F8FAFC`), CinePulse Crimson (`#E11D48`) primary CTAs, warm amber accents (`#F59E0B`), and emerald seat-available indicators (`#10B981`).
- **Typography:** `Outfit` for hero/section display titles; `Plus Jakarta Sans` for UI copy and tabular-nums pricing/countdowns.
- **Theme Strategy:** Recommend **2–3 curated, high-contrast themes** (`Midnight Cinema` default, `Pure Light` daytime mode, and `Royal Gold` festival dark) instead of 8 themes for tighter visual consistency and QA reliability.
- **Accessibility Baseline:** All text/surface pairs `>= 4.5:1` WCAG AA, `>= 44x44px` mobile touch targets, `prefers-reduced-motion` support.
