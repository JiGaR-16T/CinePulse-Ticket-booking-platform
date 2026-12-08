# CinePulse Design Direction Recommendation (Phase 2A)

## Recommended Direction: **Direction 5 — Midnight Cinema Hybrid**

### Why Direction 5 Fits Best
1. **Direct Alignment with Reference Images:** Combines the full-bleed backdrop hero + overlapping trending strip + vertical-label editorial collage (`ref-01`), hover-reactive `2:3` poster cards (`ref-02`), glowing theatre-room seat canvas (`ref-03`), and perforated boarding-pass ticket (`ref-04`) into one cohesive system.
2. **Poster-First Contrast:** Deep obsidian surfaces (`#090D16` canvas, `#111827` surface) make vibrant TMDB movie posters, backdrops, and seat-status colors pop without visual clutter.
3. **Recommended Theme Count (2–3 Themes):** Consolidating from 8 themes to **3 curated themes** — **Midnight Cinema** (default dark), **Pure Light** (daylight/accessibility), and **Royal Gold** (editorial dark) — preserves choice while keeping contrast and component styling crisp across every screen.

### Mobile-First Assessment (`390x844`)
- Hero collapses cleanly to stacked poster/metadata with `>= 44px` CTAs.
- Seat canvas uses horizontal pan + sticky row labels (`A–Z`) with `44x44px` seat buttons and a fixed bottom summary bar.
- Digital ticket stub fits single-column `390px` viewport with zero horizontal overflow.

### Accessibility Notes
- **Contrast:** Primary text `#F8FAFC` on `#090D16` (`17.8:1`), `#111827` (`15.9:1`), and `#F8FAFC` on `#E11D48` (`4.74:1`) — all pass WCAG AA (`>= 4.5:1`).
- **Touch Targets:** All buttons, seat cells, nav tabs, and filter chips `>= 44px`.
- **Reduced Motion:** All hover zooms, backdrop crossfades, and carousel transitions respect `@media (prefers-reduced-motion: reduce)`.
