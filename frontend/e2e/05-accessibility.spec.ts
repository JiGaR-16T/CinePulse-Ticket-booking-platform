import AxeBuilder from '@axe-core/playwright'
import { expect, test } from '@playwright/test'
import {
  ADMIN_EMAIL,
  ADMIN_PASS,
  CUSTOMER_EMAIL,
  CUSTOMER_PASS,
  adminLoginViaUi,
  findShowInCity,
  selectCityIfPrompted,
} from './helpers'

test.describe('E2E Scenario 13 — Accessibility Smoke (Axe + Keyboard)', () => {
  test('has zero critical axe violations on key customer and admin pages', async ({ page, request }) => {
    await page.goto('/')
    await selectCityIfPrompted(page, 'Mumbai')

    for (const path of ['/', '/movies']) {
      await page.goto(path)
      const results = await new AxeBuilder({ page }).analyze()
      const critical = results.violations.filter((v) => v.impact === 'critical')
      expect(critical, `Critical axe violations on ${path}: ${JSON.stringify(critical)}`).toEqual([])
    }

    const show = await findShowInCity(request, 'Mumbai', 2)
    await page.goto(`/shows/${show.showId}/seats`)
    const qtyModal = page.getByRole('dialog', { name: /How many seats/i })
    if (await qtyModal.isVisible({ timeout: 3000 }).catch(() => false)) {
      await qtyModal.getByRole('button', { name: /^1$/ }).click()
      await qtyModal.getByRole('button', { name: /Select Seats/i }).click()
    }
    const seatAxe = await new AxeBuilder({ page }).analyze()
    expect(seatAxe.violations.filter((v) => v.impact === 'critical')).toEqual([])

    await adminLoginViaUi(page, ADMIN_EMAIL, ADMIN_PASS)
    await page.goto('/admin/dashboard')
    const adminAxe = await new AxeBuilder({ page }).analyze()
    expect(adminAxe.violations.filter((v) => v.impact === 'critical')).toEqual([])
  })

  test('supports keyboard-only login and seat quantity modal completion', async ({ page, request }) => {
    await page.goto('/login')
    await selectCityIfPrompted(page, 'Mumbai')

    await page.locator('#login-email').focus()
    await page.keyboard.type(CUSTOMER_EMAIL)
    await page.keyboard.press('Tab')
    await page.keyboard.type(CUSTOMER_PASS)
    await page.keyboard.press('Enter')
    await expect(page).not.toHaveURL(/\/login/)

    const show = await findShowInCity(request, 'Mumbai', 2)
    await page.goto(`/shows/${show.showId}/seats`)
    const qtyModal = page.getByRole('dialog', { name: /How many seats/i })
    if (await qtyModal.isVisible({ timeout: 3000 }).catch(() => false)) {
      await qtyModal.getByRole('button', { name: /^2$/ }).focus()
      await page.keyboard.press('Enter')
      await qtyModal.getByRole('button', { name: /Select Seats/i }).focus()
      await page.keyboard.press('Enter')
      await expect(qtyModal).toBeHidden()
    }
  })
})
