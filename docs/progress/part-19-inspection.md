# Prompt #19 Workspace Inspection — Customer Screens Part 2 (Spec Section 4.12–4.24)

## 1. Current Routes & Remaining Customer Placeholders

From `frontend/src/routes/routeTable.ts` and `frontend/src/routes/AppRouter.tsx` (after Prompt #18):

- **Prompt #18 Routes Already Wired to Real Pages (`10` paths):**
  `/`, `/login`, `/register`, `/forgot-password`, `/reset-password`, `/movies`, `/movies/:id`, `/movies/:id/showtimes`, `/cinemas`, `/cinemas/:theaterId/shows`.
- **Remaining Customer `RoutePlaceholder` Entries to Replace in Prompt #19 (`11` paths covering Spec `4.12–4.24`):**
  1. `/shows/:showId/seats` (`public` layout `customer` — Seat Layout + Venue T&C, `SeatQuantityModal` trigger)
  2. `/checkout/:bookingId` (`customer` protected, layout `customer` — Booking Summary & Coupon Box)
  3. `/payment/:bookingId` (`customer` protected, layout `customer` — Simulated MOCK Payment)
  4. `/bookings/:bookingId/confirmation` (`customer` protected, layout `customer` — Booking Confirmation & WhatsApp Preview/Status)
  5. `/bookings/:bookingId/ticket` (`customer` protected, layout `customer` — Digital M-Ticket QR / Box Office Pickup / Voided Pass)
  6. `/bookings` (`customer` protected, layout `customer` — 3-Tab Booking History)
  7. `/bookings/:bookingId` (`customer` protected, layout `customer` — Booking Details, Refund Ledger & Cancel Modal)
  8. `/profile` (`customer` protected, layout `customer` — Profile, WhatsApp Opt-In & Account Settings)
  9. `/offers` (`public` layout `customer` — Promotional Offers Directory)
  10. `/notifications` (`customer` protected, layout `customer` — In-App Notification Feed & WhatsApp Previews)
  11. `/help` (`public` layout `customer` — Categorized FAQ Accordion)

- **Existing Typed API Modules Ready for Prompt #19 (`frontend/src/api/`):**
  - `shows.ts`: `getShowSeatLayout(showId)`, `getMovieShowsGrouped(movieId, query)`, `getTheaterShowsGrouped(theaterId, date)`
  - `bookings.ts`: `createBookingHold(payload, idempotencyKey)`, `cancelBookingHold(bookingId)`, `getBookingDetail(bookingId)`, `getMyBookings(params)`, `cancelBooking(bookingId, payload)`, `getBookingTicket(bookingId)`
  - `payments.ts`: `getPublicOffers()`, `validateCoupon(payload)`, `simulatePayment(payload, idempotencyKey)`, `getPaymentStatus(paymentId)`
  - `notifications.ts`: `getMyNotifications(params)`, `markNotificationRead(notificationId)`
  - `auth.ts`: `getMyProfile()`, `updateMyProfile(payload)`, `changeMyPassword(payload)`, `logoutWeb(allSessions)`

- **Current `startSeatSelection` Stub (`frontend/src/features/showtimes/seatSelection.ts`):**
  - Currently accepts `StartSeatSelectionPayload` (`showId`, `theatreName`, `movieTitle`, `startAtLocal`, `availableSeats`, `tierPriceSummary`) and navigates directly to `/shows/${show.showId}/seats?count=2` with `// TODO(#19): Open SeatQuantityModal (4.12)...`.
  - Prompt #19 removes this stub + `TODO(#19)`, mounts `SeatQuantityModal` in `CustomerLayout`, and routes to `/shows/:showId/seats?count=n` after quantity selection (`1..min(10, availableSeats)`).

---

## 2. Screen-to-Route-to-API-to-Component Map (Spec 4.12–4.24)

| Spec | Screen | Route / Trigger | Required API Calls | Components & Shared Helpers |
|---|---|---|---|---|
| **4.12** | Seat Quantity Selector | Triggered by `startSeatSelection(show)` from `4.10`/`4.11` & `"N Tickets"` chip on `4.13` | Reads pre-fetched `tierPriceSummary[]` & `availableSeats` (zero extra API call) | `SeatQuantityModal` (`Modal` desktop 440px / `BottomSheet` mobile), `seatSelection.ts` |
| **4.13** | Interactive Seat Layout & Venue T&C | `/shows/:showId/seats?count=` | `GET /api/v1/shows/{showId}/seat-layout` (+ `15s` visible poll), `POST /api/v1/bookings/hold` (`Idempotency-Key`) | `SeatLayoutPage`, `SeatHeaderBar`, `SeatCanvasViewport`, `SeatTierSection`, `SeatButton`, `SeatLegend`, `CheckoutStickyFooter`, `VenueTermsModal`, `guestSeatSelection.ts`, `idempotency.ts` |
| **4.14** | Booking Summary | `/checkout/:bookingId` | `GET /api/v1/bookings/{bookingId}`, `GET /api/v1/users/me`, `PUT /api/v1/bookings/{bookingId}/cancel-hold` | `CheckoutPage`, `HoldCountdownBanner` (`useServerCountdown`), `ContactDeliveryCard`, `PriceBreakdownCard`, `CancelHoldModal`, `HoldExpiredModal` |
| **4.15** | Coupon & Offer Application | Inline inside `/checkout/:bookingId` | `GET /api/v1/offers`, `POST /api/v1/coupons/validate` | `CouponBox` (`CouponInputBox`, `EligibleOfferChipList`, `AppliedDiscountPill`) |
| **4.16** | Simulated Payment (`MOCK` only) | `/payment/:bookingId` | `GET /api/v1/bookings/{bookingId}`, `POST /api/v1/payments/simulate` (`Idempotency-Key`), optional `GET /api/v1/payments/{id}` | `PaymentPage`, `DemoPaymentBanner`, `PaymentMethodTabs`, `MockMethodSelector`, `PaymentProcessingModal`, `PaymentOutcomeResult`, `HoldExpiredModal` |
| **4.17** | Booking Confirmation | `/bookings/:bookingId/confirmation` | `GET /api/v1/bookings/{bookingId}`, `GET /api/v1/bookings/{bookingId}/ticket`, `GET /api/v1/notifications/me?bookingId={bookingId}` (`3s` bounded poll for non-final `TEST` statuses) | `BookingConfirmationPage`, `ConfirmationBanner`, `WhatsAppConfirmationCard`, `TicketPassCard` (`DigitalTicketStub`), `PaymentReceiptBreakdown`, `ActionButtonRow` |
| **4.18** | Digital M-Ticket / Box Office / Voided Pass | `/bookings/:bookingId/ticket` | `GET /api/v1/bookings/{bookingId}/ticket`, optional `GET /api/v1/bookings/{bookingId}` (`canCancel` check & cancel flow), `PUT /api/v1/bookings/{bookingId}/cancel` | `TicketPage`, `DigitalTicketStub`, `QrCodeSvgRenderer` (`qrcode.react`), `BoxOfficePickupBanner`, `CancelBookingModal` |
| **4.19** | Booking History | `/bookings` | `GET /api/v1/bookings/user/me?tab={UPCOMING\|PAST\|CANCELLED_AND_FAILED}&page=&size=10`, optional `PUT /api/v1/bookings/{id}/cancel` | `BookingsHistoryPage`, `Tabs`, `BookingHistoryCard`, `StatusPill`, `Pagination`, `EmptyState`, `CancelBookingModal` |
| **4.20** | Booking Details & Refund Ledger | `/bookings/:bookingId` | `GET /api/v1/bookings/{bookingId}` | `BookingDetailPage`, `BookingTimeline`, `SeatSnapshotTable`, `PaymentDetailsCard`, `RefundLedgerCard`, `CancelBookingModal` |
| **4.21** | Self-Service Cancellation Modal | Modal inside `/bookings`, `/bookings/:bookingId`, `/bookings/:bookingId/ticket` | `PUT /api/v1/bookings/{bookingId}/cancel` | `CancelBookingModal` (`RefundPreviewBox`, `ReasonSelect`, danger confirm) |
| **4.22** | Profile, WhatsApp Opt-In & Settings | `/profile` | `GET /api/v1/users/me`, `PUT /api/v1/users/me`, `PUT /api/v1/users/me/password`, `POST /api/v1/users/logout` | `ProfilePage`, `WhatsAppConsentCard`, `TicketModeRadioGroup`, `ChangePasswordForm` |
| **4.23** | Offers Directory | `/offers` | `GET /api/v1/offers` | `OffersPage`, `OfferFilterChips`, `OfferCard` (`Copy Code` clipboard + fallback) |
| **4.24** | Notifications & Help | `/notifications`, `/help` | `GET /api/v1/notifications/me`, `PATCH /api/v1/notifications/{id}/read` (shared store with `CustomerLayout` bell badge); `/help` static FAQ | `NotificationsPage`, `NotificationFeedItem`, `WhatsAppMockPreviewBubble`, `DeliveryStatusPill`, `HelpPage`, `FaqAccordion`, `NotificationSyncContext` |
