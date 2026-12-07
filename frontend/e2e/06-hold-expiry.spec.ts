import { expect, test } from '@playwright/test'
import { findShowInCity, loginViaUi, registerCustomerViaApi, selectCityIfPrompted } from './helpers'

test.describe('E2E Scenario 6 (@hold-expiry) — Hold Expiry & Seat Release', () => {
  test('@hold-expiry countdown reaches 0 -> expiry modal shown and seat becomes AVAILABLE for another user', async ({
    browser,
    request,
  }) => {
    test.setTimeout(120_000)
    const userA = await registerCustomerViaApi(request)
    const userB = await registerCustomerViaApi(request)
    const show = await findShowInCity(request, 'Mumbai', 4)

    const ctxA = await browser.newContext({ viewport: { width: 1280, height: 800 } })
    const pageA = await ctxA.newPage()

    try {
      await loginViaUi(pageA, userA.email, userA.password)
      await pageA.goto(`/shows/${show.showId}/seats`)
      await selectCityIfPrompted(pageA, 'Mumbai')

      const qtyModal = pageA.getByRole('dialog', { name: /How many seats/i })
      if (await qtyModal.isVisible({ timeout: 3000 }).catch(() => false)) {
        await qtyModal.getByRole('button', { name: /^1$/ }).click()
        await qtyModal.getByRole('button', { name: /Select Seats/i }).click()
      }

      const firstSeat = pageA
        .locator('button[data-seat-status="AVAILABLE"], button[aria-label*="Available"]')
        .first()
      const seatLabel = await firstSeat.getAttribute('aria-label')
      await firstSeat.click()
      await pageA.getByRole('button', { name: /Pay ₹|Proceed|Continue/i }).first().click()
      await pageA.getByRole('dialog').getByRole('button', { name: /Accept/i }).click()
      await expect(pageA).toHaveURL(/\/checkout\/\d+/)

      // Wait for 1-minute hold TTL to expire and expiry modal to appear
      await expect(pageA.getByText(/Hold Expired|expired/i).first()).toBeVisible({ timeout: 80_000 })

      // Verify another user can now hold the same seat
      const ctxB = await browser.newContext({ viewport: { width: 1280, height: 800 } })
      const pageB = await ctxB.newPage()
      try {
        await loginViaUi(pageB, userB.email, userB.password)
        await pageB.goto(`/shows/${show.showId}/seats`)
        await selectCityIfPrompted(pageB, 'Mumbai')
        const qtyModalB = pageB.getByRole('dialog', { name: /How many seats/i })
        if (await qtyModalB.isVisible({ timeout: 3000 }).catch(() => false)) {
          await qtyModalB.getByRole('button', { name: /^1$/ }).click()
          await qtyModalB.getByRole('button', { name: /Select Seats/i }).click()
        }
        const targetSeatB = seatLabel
          ? pageB.locator(`button[aria-label="${seatLabel}"]`).first()
          : pageB.locator('button[data-seat-status="AVAILABLE"]').first()
        await expect(targetSeatB).toBeEnabled()
      } finally {
        await ctxB.close()
      }
    } finally {
      await ctxA.close()
    }
  })
})
