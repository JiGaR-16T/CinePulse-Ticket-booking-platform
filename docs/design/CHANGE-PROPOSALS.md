# CinePulse Phase 2B — Change Proposals (Direction 5: Midnight Cinema Hybrid)

- [x] **CP-01 (3-Theme Consolidation):** Consolidate theme selector from 8 themes to **3 curated WCAG AA themes**: `Midnight Cinema` (default dark), `Pure Light` (daylight accessibility), and `Royal Gold` (editorial dark). *Effort: S | Risk: Low*
- [x] **CP-02 (Poster-First Hero & Rails):** Full-width Midnight Cinema backdrop hero carousel, overlapping `Trending This Week` strip, `Coming Soon` countdowns + `Remind Me`, and `Editorial Pick` collage. *Effort: M | Risk: Low (Already implemented & verified)*
- [x] **CP-03 (Interactive Cards & Quick View):** `2:3` TMDB poster cards with hover zoom, backdrop crossfade, `QuickViewModal`, watchlist bookmark, and `Demo` badge for placeholder items. *Effort: M | Risk: Low*
- [x] **CP-04 (Seat Map & Boarding-Pass Ticket):** Glowing curved cinema screen, `44x44px` seat buttons, 5-state legend, `BookingStepper`, and perforated boarding-pass `DigitalTicketStub` with prominent demo disclaimer. *Effort: M | Risk: Low*
- [x] **CP-05 (Compulsory WhatsApp & Push UX — Phase 4):** E.164 WhatsApp input (+91 default) + consent checkbox on `/register` and `/checkout/:id`, masked display on `/profile`, and Android push deep-linking. *Effort: L | Risk: Medium*

**New Runtime Dependencies Approved:**
- Backend: `com.google.firebase:firebase-admin` (per Program Decision D2 / Phase 4C)
- Frontend/Android: `@capacitor/push-notifications` (Capacitor 8 compatible, per Phase 4C)
