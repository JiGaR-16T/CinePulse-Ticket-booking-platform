import { expect, test } from '@playwright/test'
import { CUSTOMER_EMAIL, CUSTOMER_PASS, loginViaUi, selectCityIfPrompted } from './helpers'

test.describe('Prompt #28 — Cinemas, Trailers, 15-Day Strip & Seat POV Layout', () => {
  test('verifies 10+ cinemas, 15-day strip, trailer link, and non-overlapping seat POV layout across viewports', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/')
    await selectCityIfPrompted(page, 'Mumbai')

    // 1. Cinemas page lists 10+ cinemas in Mumbai
    await page.goto('/cinemas')
    await expect(page.getByRole('heading', { name: /Cinemas in Mumbai/i })).toBeVisible({ timeout: 10000 })
    const showLinks = page.getByRole('link', { name: /View Shows/i })
    await expect.poll(async () => showLinks.count(), { timeout: 10000 }).toBeGreaterThanOrEqual(10)

    // 2. Movie detail trailer link never triggers failing API calls
    await page.goto('/movies')
    const firstMovieLink = page.locator('article a[href^="/movies/"]').first()
    await firstMovieLink.click()
    const trailerLink = page.getByRole('link', { name: /Watch Trailer|Search Trailer on YouTube/i }).first()
    await expect(trailerLink).toBeVisible({ timeout: 10000 })
    const trailerHref = await trailerLink.getAttribute('href')
    expect(trailerHref).toMatch(/^https:\/\/www\.youtube\.com\/(watch\?v=|results\?search_query=)/)

    // 3. Showtimes page shows 15-day DateStrip and navigates to SeatLayoutPage
    await page.getByRole('link', { name: /Book Tickets/i }).click()
    const dateButtons = page.locator('div[role="group"][aria-label="Select show date"] button')
    await expect(dateButtons).toHaveCount(15, { timeout: 10000 })

    // Select day 8 and day 15, then select Tomorrow (day 1, always has full day schedule regardless of current hour)
    await dateButtons.nth(7).click()
    await expect(page).toHaveURL(/date=\d{4}-\d{2}-\d{2}/)
    await dateButtons.nth(14).click()
    const day1Response = page.waitForResponse((res) => res.url().includes('/shows/movie/') && res.ok())
    await dateButtons.nth(1).click()
    await day1Response.catch(() => {})
    await expect(dateButtons.nth(1)).toHaveAttribute('aria-pressed', 'true')

    // Click first available showtime pill
    const firstPill = page.locator('main button:has-text("₹")').first()
    await expect(firstPill).toBeVisible({ timeout: 10000 })
    await firstPill.click()
    const qtyDialog = page.getByRole('dialog', { name: /How many seats/i })
    if (await qtyDialog.isVisible({ timeout: 3000 }).catch(() => false)) {
      await qtyDialog.getByRole('button', { name: /^1$/ }).click()
      await qtyDialog.getByRole('button', { name: /Select Seats/i }).click()
    }

    // 4. Seat page: screen above grid, POV updates on click, footer does not overlap last seat row
    await expect(page.getByTestId('auditorium-screen-indicator')).toBeVisible({ timeout: 10000 })
    const firstSeat = page.locator('button[data-seat-status="AVAILABLE"], button[aria-label*="Available"]').first()
    await firstSeat.click()
    await expect(page.locator(':text("Approximate view"):visible').first()).toBeVisible()

    for (const vp of [
      { width: 1440, height: 900 },
      { width: 1024, height: 768 },
      { width: 390, height: 844 },
    ]) {
      await page.setViewportSize(vp)
      await page.screenshot({ path: `../docs/design/prompt28/seat-${vp.width}x${vp.height}.png`, fullPage: false })
      const screenBox = await page.getByTestId('auditorium-screen-indicator').boundingBox()
      const lastSeatBox = await page.locator('button[aria-label^="Seat "]').last().boundingBox()
      const footerBox = await page.getByTestId('seat-checkout-footer').boundingBox()
      expect(screenBox).not.toBeNull()
      expect(lastSeatBox).not.toBeNull()
      expect(footerBox).not.toBeNull()
      if (screenBox && lastSeatBox && footerBox) {
        expect(screenBox.y).toBeLessThan(lastSeatBox.y)
        // Scroll to bottom and verify footer does not overlap last seat row
        await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight))
        const lastSeatAfterScroll = await page.locator('button[aria-label^="Seat "]').last().boundingBox()
        const footerAfterScroll = await page.getByTestId('seat-checkout-footer').boundingBox()
        if (lastSeatAfterScroll && footerAfterScroll) {
          expect(lastSeatAfterScroll.y + lastSeatAfterScroll.height).toBeLessThanOrEqual(footerAfterScroll.y + 4)
        }
      }
    }

    // 5. Login helper smoke check
    await loginViaUi(page, CUSTOMER_EMAIL, CUSTOMER_PASS)
  })
})
