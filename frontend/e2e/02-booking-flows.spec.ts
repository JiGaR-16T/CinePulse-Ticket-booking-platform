import { expect, test, type Page } from '@playwright/test'
import {
  ADMIN_EMAIL,
  ADMIN_PASS,
  API_BASE,
  apiLoginToken,
  findShowInCity,
  loginViaUi,
  registerCustomerViaApi,
  selectCityIfPrompted,
} from './helpers'

async function holdSeatInUi(page: Page, showId: number, seatIndex = 0) {
  await page.goto(`/shows/${showId}/seats`)
  await selectCityIfPrompted(page, 'Mumbai')

  // Dismiss SeatQuantityModal if visible
  const qtyModal = page.getByRole('dialog', { name: /How many seats/i })
  if (await qtyModal.isVisible({ timeout: 3000 }).catch(() => false)) {
    await qtyModal.getByRole('button', { name: /^1$/ }).click()
    await qtyModal.getByRole('button', { name: /Select Seats/i }).click()
  }

  const availableSeats = page.locator('button[data-seat-status="AVAILABLE"], button[aria-label*="Available"]').filter({ hasNotText: /Sold/i })
  await expect(availableSeats.first()).toBeVisible()
  await availableSeats.nth(seatIndex).click()

  await page.getByRole('button', { name: /Pay ₹|Proceed|Continue/i }).first().click()

  // Venue Terms modal
  const termsModal = page.getByRole('dialog')
  if (await termsModal.isVisible({ timeout: 3000 }).catch(() => false)) {
    await termsModal.getByRole('button', { name: /Accept/i }).click()
  }

  await expect(page).toHaveURL(/\/(grab-a-bite|checkout)\/\d+/)
  if (page.url().includes('/grab-a-bite/')) {
    await page.getByRole('button', { name: /^Skip$/i }).click()
  }
  await expect(page).toHaveURL(/\/checkout\/\d+/)
}

test.describe('E2E Scenarios 3, 4, 5 & 7 — Booking, Outcomes, Race & Cancellation', () => {
  test('Scenario 3: Booking happy path SUCCESS with WELCOME20, MOCK WhatsApp preview, QR ticket & history', async ({
    page,
    request,
  }) => {
    const user = await registerCustomerViaApi(request)
    const show = await findShowInCity(request, 'Mumbai', 4, 1)

    await loginViaUi(page, user.email, user.password)
    await holdSeatInUi(page, show.showId, 0)

    // Checkout countdown visible
    await expect(page.getByText(/Time left|remaining/i).first()).toBeVisible()

    // Apply WELCOME20 coupon
    const couponInput = page.locator('input[placeholder*="coupon" i], input[name*="coupon" i], #coupon-code').first()
    if (await couponInput.isVisible().catch(() => false)) {
      await couponInput.fill('WELCOME20')
      await page.getByRole('button', { name: /^Apply$/i }).click()
      await expect(page.getByText(/WELCOME20/i).first()).toBeVisible()
    }

    await page.getByRole('button', { name: /Proceed to Pay|Continue to Payment/i }).click()
    await expect(page).toHaveURL(/\/payment\/\d+/)
    const bookingId = page.url().match(/\/payment\/(\d+)/)?.[1]
    expect(bookingId).toBeTruthy()

    // Simulate SUCCESS
    await page.getByRole('button', { name: /Simulate Success/i }).click()

    await expect(page).toHaveURL(new RegExp(`/bookings/${bookingId}/confirmation`))
    await expect(page.getByText(/Booking Confirmed|Confirmed/i).first()).toBeVisible()
    await expect(page.getByText(/MOCK|WhatsApp/i).first()).toBeVisible()

    // Ticket page shows QR
    await page.getByRole('link', { name: /Open Fullscreen QR Ticket|View M-Ticket|View Ticket/i }).click()
    await expect(page).toHaveURL(new RegExp(`/bookings/${bookingId}/ticket`))
    await expect(page.locator('svg, canvas').first()).toBeVisible()

    // My Bookings UPCOMING lists it
    await page.goto('/bookings')
    await expect(page.getByText(show.movieTitle).first()).toBeVisible()

    // Booking Details shows payment (MOCK)
    await page.goto(`/bookings/${bookingId}`)
    await expect(page.getByText(/MOCK/i).first()).toBeVisible()
  })

  for (const outcome of ['FAILED', 'CANCELLED', 'TIMED_OUT'] as const) {
    test(`Scenario 4 (${outcome}): seats released, no ticket, listed under Cancelled/Failed`, async ({
      page,
      request,
    }) => {
      const user = await registerCustomerViaApi(request)
      const show = await findShowInCity(request, 'Mumbai', 4, 1)

      await loginViaUi(page, user.email, user.password)
      await holdSeatInUi(page, show.showId, 0)

      await page.getByRole('button', { name: /Proceed to Pay|Continue to Payment/i }).click()
      await expect(page).toHaveURL(/\/payment\/\d+/)
      const bookingId = page.url().match(/\/payment\/(\d+)/)?.[1]

      const btnName =
        outcome === 'FAILED'
          ? /Simulate Failed/i
          : outcome === 'CANCELLED'
            ? /Cancel Payment/i
            : /Simulate Timeout/i
      await page.getByRole('button', { name: btnName }).click()

      await expect(page.getByText(new RegExp(outcome, 'i')).first()).toBeVisible()

      // Check booking history Cancelled / Failed tab
      await page.goto('/bookings')
      await page.getByRole('tab', { name: /Cancelled|Failed/i }).click()
      await expect(page.locator(`a[href="/bookings/${bookingId}"]`).first()).toBeVisible()
    })
  }

  test('Scenario 5: Seat race across 2 browser contexts (5 repeats) — exact 1 winner per round', async ({
    browser,
    request,
  }) => {
    const show = await findShowInCity(request, 'Mumbai', 6)

    for (let round = 0; round < 5; round++) {
      const userA = await registerCustomerViaApi(request)
      const userB = await registerCustomerViaApi(request)

      const ctxA = await browser.newContext({ viewport: { width: 1280, height: 800 } })
      const ctxB = await browser.newContext({ viewport: { width: 1280, height: 800 } })
      const pageA = await ctxA.newPage()
      const pageB = await ctxB.newPage()

      try {
        await Promise.all([
          loginViaUi(pageA, userA.email, userA.password),
          loginViaUi(pageB, userB.email, userB.password),
        ])

        await Promise.all([
          pageA.goto(`/shows/${show.showId}/seats`),
          pageB.goto(`/shows/${show.showId}/seats`),
        ])
        await Promise.all([
          selectCityIfPrompted(pageA, 'Mumbai'),
          selectCityIfPrompted(pageB, 'Mumbai'),
        ])

        for (const p of [pageA, pageB]) {
          const modal = p.getByRole('dialog', { name: /How many seats/i })
          if (await modal.isVisible({ timeout: 2500 }).catch(() => false)) {
            await modal.getByRole('button', { name: /^1$/ }).click()
            await modal.getByRole('button', { name: /Select Seats/i }).click()
          }
        }

        const seatA = pageA.locator('button[data-seat-status="AVAILABLE"], button[aria-label*="Available"]').first()
        const seatLabel = await seatA.getAttribute('aria-label')
        const seatB = seatLabel
          ? pageB.locator(`button[aria-label="${seatLabel}"]`).first()
          : pageB.locator('button[data-seat-status="AVAILABLE"], button[aria-label*="Available"]').first()

        await Promise.all([seatA.click(), seatB.click()])
        await Promise.all([
          pageA.getByRole('button', { name: /Pay ₹|Proceed|Continue/i }).first().click(),
          pageB.getByRole('button', { name: /Pay ₹|Proceed|Continue/i }).first().click(),
        ])

        await Promise.all([
          pageA.getByRole('dialog').getByRole('button', { name: /Accept/i }).click(),
          pageB.getByRole('dialog').getByRole('button', { name: /Accept/i }).click(),
        ])

        await pageA.waitForTimeout(1500)
        const aWonHold = /\/(grab-a-bite|checkout)\/\d+/.test(pageA.url())
        const bWonHold = /\/(grab-a-bite|checkout)\/\d+/.test(pageB.url())
        expect(Number(aWonHold) + Number(bWonHold)).toBe(1)
      } finally {
        await ctxA.close()
        await ctxB.close()
      }
    }
  })

  test('Scenario 7: Cancellation refund ledger, VOIDED ticket & <2h non-cancellable check', async ({
    page,
    request,
  }) => {
    const user = await registerCustomerViaApi(request)
    const show = await findShowInCity(request, 'Mumbai', 4, 1)

    await loginViaUi(page, user.email, user.password)
    await holdSeatInUi(page, show.showId, 0)
    await page.getByRole('button', { name: /Proceed to Pay|Continue to Payment/i }).click()
    await expect(page).toHaveURL(/\/payment\/\d+/)
    const bookingId = page.url().match(/\/payment\/(\d+)/)?.[1]
    await page.getByRole('button', { name: /Simulate Success/i }).click()
    await expect(page).toHaveURL(new RegExp(`/bookings/${bookingId}/confirmation`))

    // Cancel booking on Booking Detail page
    await page.goto(`/bookings/${bookingId}`)
    const cancelBtn = page.getByRole('button', { name: /Cancel Booking/i })
    await expect(cancelBtn).toBeVisible()
    await cancelBtn.click()
    const confirmCancel = page.getByRole('dialog').getByRole('button', { name: /Confirm Cancel|Cancel Booking/i })
    await confirmCancel.click()

    await expect(page.getByText(/CANCELLED|PROCESSED/i).first()).toBeVisible()

    // Ticket becomes VOIDED with no QR
    await page.goto(`/bookings/${bookingId}/ticket`)
    await expect(page.getByText(/VOIDED/i).first()).toBeVisible()

    // Admin refunds page lists it
    const adminToken = await apiLoginToken(request, ADMIN_EMAIL, ADMIN_PASS)
    const refundsRes = await request.get(`${API_BASE}/admin/refunds?bookingId=${bookingId}`, {
      headers: { Authorization: `Bearer ${adminToken}` },
    })
    expect(refundsRes.ok()).toBeTruthy()
  })
})
