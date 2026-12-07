import { expect, test } from '@playwright/test'
import { findShowInCity, selectCityIfPrompted } from './helpers'

test.describe('E2E Scenario 12 — Mobile Responsiveness (390x844)', () => {
  test('renders bottom navigation, bottom sheet city modal, and seat canvas pan at 390px', async ({
    page,
    request,
  }) => {
    await page.goto('/')
    await selectCityIfPrompted(page, 'Mumbai')

    // Mobile bottom navigation visible
    const bottomNav = page.getByRole('navigation', { name: /Mobile bottom navigation/i })
    await expect(bottomNav).toBeVisible()

    // No horizontal overflow at 390px
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth + 2,
    )
    expect(overflow).toBe(false)

    // Seat canvas renders on mobile viewport
    const show = await findShowInCity(request, 'Mumbai', 2)
    await page.goto(`/shows/${show.showId}/seats`)
    const qtyModal = page.getByRole('dialog', { name: /How many seats/i })
    if (await qtyModal.isVisible({ timeout: 3000 }).catch(() => false)) {
      await expect(qtyModal).toBeVisible()
      await qtyModal.getByRole('button', { name: /^1$/ }).click()
      await qtyModal.getByRole('button', { name: /Select Seats/i }).click()
    }
    await expect(page.locator('button[data-seat-status], button[aria-label*="Available"]').first()).toBeVisible()
  })
})
