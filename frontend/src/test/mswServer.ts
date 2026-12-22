import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import {
  MOCK_ADMIN_BOOKINGS,
  MOCK_ADMIN_COUPONS,
  MOCK_ADMIN_MOVIES,
  MOCK_ADMIN_NOTIFICATIONS_RESPONSE,
  MOCK_ADMIN_PAYMENTS,
  MOCK_ADMIN_REFUNDS,
  MOCK_ADMIN_REVIEWS,
  MOCK_ADMIN_SCREENS,
  MOCK_ADMIN_SEATS,
  MOCK_ADMIN_SHOWS,
  MOCK_ADMIN_THEATERS,
  MOCK_ADMIN_USERS,
  MOCK_AUDIT_LOGS,
  MOCK_BOOKING_CONFIRMED_DETAIL,
  MOCK_BOOKING_SUMMARIES,
  MOCK_CITIES,
  MOCK_DASHBOARD_STATS,
  MOCK_FORMATS,
  MOCK_GENRES,
  MOCK_LANGUAGES,
  MOCK_MOVIE_DETAIL,
  MOCK_MOVIE_SHOWS_GROUPED,
  MOCK_MOVIES,
  MOCK_NOTIFICATIONS,
  MOCK_OCCUPANCY_REPORT,
  MOCK_OFFERS,
  MOCK_REVIEWS,
  MOCK_SEAT_CATEGORIES,
  MOCK_SEAT_LAYOUT,
  MOCK_SHOWS_REVENUE_REPORT,
  MOCK_THEATER_SHOWS_GROUPED,
  MOCK_THEATERS,
  MOCK_TICKET_M_TICKET,
  MOCK_USER_PROFILE,
} from './fixtures'

export const defaultHandlers = [
  http.get('*/api/v1/payments/stripe/config', () =>
    HttpResponse.json({ enabled: false, publishableKey: null, testMode: true }),
  ),
  http.get('*/api/v1/food/menu', () =>
    HttpResponse.json({
      categories: [{ id: 1, name: 'Popcorn', displayOrder: 1, active: true }],
      items: [
        {
          id: 1,
          categoryId: 1,
          categoryName: 'Popcorn',
          name: 'Salted Popcorn',
          description: 'Classic salted popcorn',
          portionLabel: 'Tub',
          price: 210,
          imageUrl: '/fnb/salted-popcorn.jpg',
          veg: true,
          available: true,
          active: true,
          maxQtyPerOrder: 10,
        },
      ],
      combos: [],
    }),
  ),
  http.get('*/api/v1/bookings/:id/food', () => new HttpResponse(null, { status: 204 })),
  http.put('*/api/v1/bookings/:id/food', () => new HttpResponse(null, { status: 204 })),
  http.get('*/api/v1/admin/food/orders', () => HttpResponse.json([])),
  http.get('*/api/v1/users/me/preferences', () =>
    HttpResponse.json({
      themeId: 'midnight-cinema',
      preferredGenres: [],
      preferredLanguages: [],
    }),
  ),
  http.put('*/api/v1/users/me/preferences', async ({ request }) => {
    const body = (await request.json().catch(() => ({}))) as Record<string, unknown>
    return HttpResponse.json({
      themeId: typeof body.themeId === 'string' ? body.themeId : 'midnight-cinema',
      preferredGenres: Array.isArray(body.preferredGenres) ? body.preferredGenres : [],
      preferredLanguages: Array.isArray(body.preferredLanguages) ? body.preferredLanguages : [],
    })
  }),
  http.get('*/api/v1/users/me/watchlist', () => HttpResponse.json([])),
  http.post('*/api/v1/users/me/watchlist/:movieId', () => HttpResponse.json([])),
  http.delete('*/api/v1/users/me/watchlist/:movieId', () => HttpResponse.json([])),
  http.post('*/api/v1/users/refresh', () =>
    HttpResponse.json(
      {
        status: 401,
        code: 'MISSING_REFRESH_COOKIE',
        title: 'Unauthorized',
        detail: 'Refresh token cookie is required',
      },
      { status: 401 },
    ),
  ),
  http.get('*/api/v1/notifications/me', () =>
    HttpResponse.json({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      last: true,
    }),
  ),
  http.get('*/api/v1/config/booking-window', () => {
    const today = new Date()
    const fmt = new Intl.DateTimeFormat('en-CA', {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      timeZone: 'Asia/Kolkata',
    })
    const firstDate = fmt.format(today)
    const lastDate = fmt.format(new Date(today.getTime() + 14 * 86_400_000))
    return HttpResponse.json({
      days: 15,
      firstDate,
      lastDate,
    })
  }),
  http.get('*/api/v1/cities', ({ request }) => {
    const url = new URL(request.url)
    const search = url.searchParams.get('search')?.trim().toLowerCase() ?? ''
    const filtered = search
      ? MOCK_CITIES.filter(
          (c) =>
            c.name.toLowerCase().includes(search) ||
            c.state.toLowerCase().includes(search),
        )
      : MOCK_CITIES
    return HttpResponse.json(filtered)
  }),
  http.get('*/api/v1/genres', () => HttpResponse.json(MOCK_GENRES)),
  http.get('*/api/v1/languages', () => HttpResponse.json(MOCK_LANGUAGES)),
  http.get('*/api/v1/formats', () => HttpResponse.json(MOCK_FORMATS)),
  http.get('*/api/v1/offers', () => HttpResponse.json(MOCK_OFFERS)),
  http.get('*/api/v1/movies/filter', ({ request }) => {
    const url = new URL(request.url)
    const status = url.searchParams.get('status') ?? 'NOW_SHOWING'
    const title = url.searchParams.get('title')?.trim().toLowerCase() ?? ''
    let items = MOCK_MOVIES
    if (status !== 'ALL') {
      items = items.filter((m) => m.derivedStatus === status)
    }
    if (title) {
      items = items.filter((m) => m.title.toLowerCase().includes(title))
    }
    return HttpResponse.json({
      content: items,
      page: 0,
      size: 12,
      totalElements: items.length,
      totalPages: items.length > 0 ? 1 : 0,
      last: true,
    })
  }),
  http.get('*/api/v1/movies/:id/reviews', () =>
    HttpResponse.json({
      content: MOCK_REVIEWS,
      page: 0,
      size: 5,
      totalElements: MOCK_REVIEWS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/movies/:id', () => HttpResponse.json(MOCK_MOVIE_DETAIL)),
  http.get('*/api/v1/theaters/city/:cityId', ({ request }) => {
    const url = new URL(request.url)
    const search = url.searchParams.get('search')?.trim().toLowerCase() ?? ''
    const filtered = search
      ? MOCK_THEATERS.filter(
          (t) =>
            t.name.toLowerCase().includes(search) ||
            (t.area?.toLowerCase().includes(search) ?? false),
        )
      : MOCK_THEATERS
    return HttpResponse.json(filtered)
  }),
  http.get('*/api/v1/shows/movie/:movieId/grouped', () =>
    HttpResponse.json(MOCK_MOVIE_SHOWS_GROUPED),
  ),
  http.get('*/api/v1/shows/theater/:theaterId/grouped', () =>
    HttpResponse.json(MOCK_THEATER_SHOWS_GROUPED),
  ),
  http.get('*/api/v1/shows/:showId/seat-layout', () =>
    HttpResponse.json(MOCK_SEAT_LAYOUT),
  ),
  http.get('*/api/v1/users/me', () => HttpResponse.json(MOCK_USER_PROFILE)),
  http.get('*/api/v1/bookings/user/me', () =>
    HttpResponse.json({
      content: MOCK_BOOKING_SUMMARIES,
      page: 0,
      size: 10,
      totalElements: MOCK_BOOKING_SUMMARIES.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/bookings/:id/ticket', () =>
    HttpResponse.json(MOCK_TICKET_M_TICKET),
  ),
  http.get('*/api/v1/bookings/:id', ({ params }) => {
    const id = Number(params.id)
    if (id === 42) {
      return HttpResponse.json({
        ...MOCK_BOOKING_CONFIRMED_DETAIL,
        bookingId: 42,
        status: 'HOLD',
        holdExpiresAt: '2099-01-01T00:10:00Z',
        serverTime: '2099-01-01T00:00:00Z',
        payment: null,
        canCancel: false,
        ticketSummary: null,
      })
    }
    return HttpResponse.json(MOCK_BOOKING_CONFIRMED_DETAIL)
  }),
  http.patch('*/api/v1/notifications/:id/read', ({ params }) =>
    HttpResponse.json({ id: Number(params.id), inAppRead: true }),
  ),
  http.get('*/api/v1/notifications/me', () =>
    HttpResponse.json({
      content: MOCK_NOTIFICATIONS,
      page: 0,
      size: 20,
      totalElements: MOCK_NOTIFICATIONS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  // Admin Part 1 (5.2 - 5.10) default GET handlers
  http.get('*/api/v1/admin/dashboard/stats', () =>
    HttpResponse.json(MOCK_DASHBOARD_STATS),
  ),
  http.get('*/api/v1/admin/users', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_USERS,
      page: 0,
      size: 12,
      totalElements: MOCK_ADMIN_USERS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/admin/cities', () =>
    HttpResponse.json({
      content: MOCK_CITIES,
      page: 0,
      size: 12,
      totalElements: MOCK_CITIES.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/admin/genres', () => HttpResponse.json(MOCK_GENRES)),
  http.get('*/api/v1/admin/languages', () => HttpResponse.json(MOCK_LANGUAGES)),
  http.get('*/api/v1/admin/formats', () => HttpResponse.json(MOCK_FORMATS)),
  http.get('*/api/v1/admin/movies', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_MOVIES,
      page: 0,
      size: 12,
      totalElements: MOCK_ADMIN_MOVIES.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/admin/theaters', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_THEATERS,
      page: 0,
      size: 12,
      totalElements: MOCK_ADMIN_THEATERS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/admin/screens/:screenId/seats', () =>
    HttpResponse.json(MOCK_ADMIN_SEATS),
  ),
  http.get('*/api/v1/admin/screens', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_SCREENS,
      page: 0,
      size: 12,
      totalElements: MOCK_ADMIN_SCREENS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.get('*/api/v1/admin/seat-categories', () =>
    HttpResponse.json(MOCK_SEAT_CATEGORIES),
  ),
  http.get('*/api/v1/admin/shows', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_SHOWS,
      page: 0,
      size: 12,
      totalElements: MOCK_ADMIN_SHOWS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.put('*/api/v1/admin/shows/:showId/cancel', ({ params }) =>
    HttpResponse.json({
      showId: Number(params.showId),
      showStatus: 'CANCELLED',
      cancelledBookings: 2,
      refundedBookings: 2,
      zeroAmountBookings: 0,
      skippedUsedTickets: 0,
      failures: [],
    }),
  ),
  http.get('*/api/v1/admin/bookings', ({ request }) => {
    const url = new URL(request.url)
    const statusParam = url.searchParams.get('status')
    const refParam = (url.searchParams.get('ref') ?? url.searchParams.get('bookingReference'))?.trim().toLowerCase()
    const showIdParam = url.searchParams.get('showId')
    const filtered = MOCK_ADMIN_BOOKINGS.filter((item) => {
      if (statusParam && item.status !== statusParam) return false
      if (showIdParam && item.showId !== Number(showIdParam)) return false
      if (refParam && !item.bookingReference.toLowerCase().includes(refParam)) return false
      return true
    })
    return HttpResponse.json({
      content: filtered,
      page: 0,
      size: 20,
      totalElements: filtered.length,
      totalPages: 1,
      last: true,
    })
  }),
  http.put('*/api/v1/admin/bookings/:bookingId/cancel', ({ params }) =>
    HttpResponse.json({
      bookingId: Number(params.bookingId),
      status: 'CANCELLED',
      cancelledAt: '2026-12-07T12:20:00Z',
      refundId: 21,
      refundRef: 'MOCK_REF_20261207_21',
      refundMode: 'MOCK',
      refundStatus: 'PROCESSED',
      refundAmount: 700,
    }),
  ),
  http.get('*/api/v1/admin/payments', ({ request }) => {
    const url = new URL(request.url)
    const statusParam = url.searchParams.get('paymentStatus')
    const modeParam = url.searchParams.get('paymentMode')
    const methodParam = url.searchParams.get('method')
    const txRefParam = url.searchParams.get('transactionRef')?.trim().toLowerCase()
    const filtered = MOCK_ADMIN_PAYMENTS.filter((item) => {
      if (statusParam && item.paymentStatus !== statusParam) return false
      if (modeParam && item.paymentMode !== modeParam) return false
      if (methodParam && item.paymentMethod !== methodParam) return false
      if (txRefParam && !item.transactionRef.toLowerCase().startsWith(txRefParam)) return false
      return true
    })
    return HttpResponse.json({
      content: filtered,
      page: 0,
      size: 20,
      totalElements: filtered.length,
      totalPages: 1,
      last: true,
    })
  }),
  http.get('*/api/v1/admin/refunds', ({ request }) => {
    const url = new URL(request.url)
    const statusParam = url.searchParams.get('refundStatus')
    const modeParam = url.searchParams.get('refundMode')
    const bookingIdParam = url.searchParams.get('bookingId')
    const refParam = url.searchParams.get('refundRef')?.trim().toLowerCase()
    const filtered = MOCK_ADMIN_REFUNDS.filter((item) => {
      if (statusParam && item.refundStatus !== statusParam) return false
      if (modeParam && item.refundMode !== modeParam) return false
      if (bookingIdParam && item.bookingId !== Number(bookingIdParam)) return false
      if (refParam && !item.refundRef.toLowerCase().startsWith(refParam)) return false
      return true
    })
    return HttpResponse.json({
      content: filtered,
      page: 0,
      size: 20,
      totalElements: filtered.length,
      totalPages: 1,
      last: true,
    })
  }),
  http.post('*/api/v1/admin/refunds/:refundId/retry', ({ params }) =>
    HttpResponse.json({
      ...MOCK_ADMIN_REFUNDS[0],
      id: Number(params.refundId),
      refundStatus: 'PROCESSED',
      completedAt: '2026-12-07T12:25:00Z',
    }),
  ),
  http.post('*/api/v1/admin/tickets/validate', () =>
    HttpResponse.json({
      valid: true,
      ticketCode: 'TKT-DEMO-001',
      status: 'USED',
      seats: ['B1', 'B2'],
      movieTitle: 'Echoes of Horizon',
      scannedAt: '2026-12-07T12:30:00Z',
    }),
  ),
  http.post('*/api/v1/admin/tickets/manual-verify', () =>
    HttpResponse.json({
      valid: true,
      ticketCode: 'TKT-PICKUP-002',
      deliveryMode: 'BOX_OFFICE_PICKUP',
      status: 'USED',
      verifiedByAdminId: 1,
      scannedAt: '2026-12-07T12:31:00Z',
    }),
  ),
  http.get('*/api/v1/admin/coupons', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_COUPONS,
      page: 0,
      size: 20,
      totalElements: MOCK_ADMIN_COUPONS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.post('*/api/v1/admin/coupons', async ({ request }) => {
    const body = (await request.json()) as Record<string, unknown>
    return HttpResponse.json(
      {
        ...MOCK_ADMIN_COUPONS[0],
        ...body,
        id: 2,
        usedCount: 0,
      },
      { status: 201 },
    )
  }),
  http.put('*/api/v1/admin/coupons/:id', async ({ params, request }) => {
    const body = (await request.json()) as Record<string, unknown>
    return HttpResponse.json({
      ...MOCK_ADMIN_COUPONS[0],
      ...body,
      id: Number(params.id),
    })
  }),
  http.delete('*/api/v1/admin/coupons/:id', () => new HttpResponse(null, { status: 204 })),
  http.get('*/api/v1/admin/reviews', () =>
    HttpResponse.json({
      content: MOCK_ADMIN_REVIEWS,
      page: 0,
      size: 20,
      totalElements: MOCK_ADMIN_REVIEWS.length,
      totalPages: 1,
      last: true,
    }),
  ),
  http.delete('*/api/v1/admin/reviews/:id', () => new HttpResponse(null, { status: 204 })),
  http.get('*/api/v1/admin/audit-logs', ({ request }) => {
    const url = new URL(request.url)
    const actionParam = url.searchParams.get('action')?.trim().toUpperCase()
    const entityParam = url.searchParams.get('entityType')?.trim().toUpperCase()
    const actorParam = url.searchParams.get('actorUserId')
    const filtered = MOCK_AUDIT_LOGS.filter((item) => {
      if (actionParam && !item.action.toUpperCase().startsWith(actionParam)) return false
      if (entityParam && item.entityType.toUpperCase() !== entityParam) return false
      if (actorParam && item.actorUserId !== Number(actorParam)) return false
      return true
    })
    return HttpResponse.json({
      content: filtered,
      page: 0,
      size: 20,
      totalElements: filtered.length,
      totalPages: 1,
      last: true,
    })
  }),
  http.get('*/api/v1/admin/reports/shows-revenue', () =>
    HttpResponse.json(MOCK_SHOWS_REVENUE_REPORT),
  ),
  http.get('*/api/v1/admin/reports/occupancy', () =>
    HttpResponse.json(MOCK_OCCUPANCY_REPORT),
  ),
  http.get('*/api/v1/admin/reports/export', () =>
    new HttpResponse('showId,movieTitle\n501,Echoes of Horizon\n', {
      status: 200,
      headers: {
        'Content-Type': 'text/csv; charset=utf-8',
        'Content-Disposition': 'attachment; filename="cinepulse-shows-revenue.csv"',
      },
    }),
  ),
  http.get('*/api/v1/admin/notifications', ({ request }) => {
    const url = new URL(request.url)
    const deliveryMode = url.searchParams.get('deliveryMode')
    const statusParam = url.searchParams.get('status')
    const channelParam = url.searchParams.get('channel')
    const refParam = url.searchParams.get('bookingReference')?.trim().toLowerCase()
    const filtered = MOCK_ADMIN_NOTIFICATIONS_RESPONSE.notifications.content.filter((item) => {
      if (deliveryMode && item.deliveryMode !== deliveryMode) return false
      if (statusParam && item.status !== statusParam) return false
      if (channelParam && item.channel !== channelParam) return false
      if (refParam && !(item.bookingReference ?? '').toLowerCase().includes(refParam)) return false
      return true
    })
    return HttpResponse.json({
      ...MOCK_ADMIN_NOTIFICATIONS_RESPONSE,
      notifications: {
        ...MOCK_ADMIN_NOTIFICATIONS_RESPONSE.notifications,
        content: filtered,
        totalElements: filtered.length,
      },
    })
  }),
  http.post('*/api/v1/admin/notifications/:id/retry', ({ params }) =>
    HttpResponse.json({
      notificationId: Number(params.id),
      status: 'QUEUED',
      reservedAttemptCount: 4,
      providerMessageId: null,
      failureReason: null,
      updatedAt: '2026-12-07T12:35:00Z',
    }),
  ),
  http.get('*/api/v1/notifications/push-tokens', () =>
    HttpResponse.json([
      {
        id: 1,
        platform: 'ANDROID',
        deviceIdentifier: 'pixel-demo',
        active: true,
        createdAt: '2026-12-07T10:00:00Z',
        lastSeenAt: '2026-12-07T12:00:00Z',
        tokenPreview: '***demo12',
      },
    ]),
  ),
  http.post('*/api/v1/notifications/push-tokens', async ({ request }) => {
    const body = (await request.json()) as {
      platform?: string
      deviceIdentifier?: string
    }
    return HttpResponse.json(
      {
        id: 2,
        platform: body.platform ?? 'WEB',
        deviceIdentifier: body.deviceIdentifier ?? 'web-demo',
        active: true,
        createdAt: '2026-12-07T12:00:00Z',
        lastSeenAt: '2026-12-07T12:00:00Z',
        tokenPreview: '***web999',
      },
      { status: 201 },
    )
  }),
  http.delete('*/api/v1/notifications/push-tokens', () =>
    new HttpResponse(null, { status: 204 }),
  ),
  http.post('*/api/v1/notifications/push-tokens/test', () =>
    HttpResponse.json({
      activeDeviceCount: 1,
      sentCount: 0,
      failedCount: 0,
      firebaseConfigured: false,
      message: 'Firebase Admin credentials are not configured on the backend.',
    }),
  ),
  // Experience features (Reminders, Support Tickets, Events, Loyalty, Admin Settings)
  http.get('*/api/v1/reminders', () => HttpResponse.json([])),
  http.post('*/api/v1/reminders/:movieId', ({ params }) =>
    HttpResponse.json({ movieId: Number(params.movieId), createdAt: '2026-12-12T00:00:00Z' }, { status: 201 }),
  ),
  http.delete('*/api/v1/reminders/:movieId', () => new HttpResponse(null, { status: 204 })),
  http.get('*/api/v1/support/tickets', () => HttpResponse.json([])),
  http.post('*/api/v1/support/tickets', async ({ request }) => {
    const body = (await request.json()) as { category?: string; subject?: string; message?: string }
    return HttpResponse.json(
      {
        id: 1,
        ticketRef: 'SUP-TEST-001',
        userId: 1,
        userEmail: 'aarav@cinepulse.local',
        category: body.category ?? 'BOOKING',
        subject: body.subject ?? 'Test',
        message: body.message ?? 'Test message',
        status: 'OPEN',
        adminReply: null,
        createdAt: '2026-12-12T00:00:00Z',
        updatedAt: '2026-12-12T00:00:00Z',
      },
      { status: 201 },
    )
  }),
  http.get('*/api/v1/events', () => HttpResponse.json([])),
  http.get('*/api/v1/events/bookings/me', () => HttpResponse.json([])),
  http.get('*/api/v1/loyalty/me', () =>
    HttpResponse.json({ pointsBalance: 250, lifetimeEarned: 250, demoProgramme: true, transactions: [] }),
  ),
  http.get('*/api/v1/admin/support/tickets', () => HttpResponse.json([])),
  http.get('*/api/v1/admin/events', () => HttpResponse.json([])),
  http.get('*/api/v1/admin/settings', () =>
    HttpResponse.json([
      {
        key: 'seat_lock_minutes',
        value: '10',
        description: 'Seat lock duration',
        updatedAt: '2026-12-12T00:00:00Z',
      },
    ]),
  ),
]

export const server = setupServer(...defaultHandlers)
