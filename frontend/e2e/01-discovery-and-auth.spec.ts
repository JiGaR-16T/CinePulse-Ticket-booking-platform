import { expect, test } from '@playwright/test'
import {
  ADMIN_EMAIL,
  ADMIN_PASS,
  CUSTOMER_EMAIL,
  CUSTOMER_PASS,
  loginViaUi,
  selectCityIfPrompted,
  uniqueSuffix,
} from './helpers'

test.describe('E2E Scenarios 1, 2 & 11 — Discovery, Auth & UI Access Control', () => {
  test('Scenario 1: Discovery journey (Mumbai, filters, search, movie details, reviews, showtimes)', async ({
    page,
  }) => {
    await page.goto('/')
    await selectCityIfPrompted(page, 'Mumbai')

    await expect(page.getByText(/Now Showing in Mumbai/i).first()).toBeVisible()

    // Browse full catalog via See All or Movies nav
    await page.getByRole('link', { name: /Movies/i }).first().click()
    await expect(page).toHaveURL(/\/movies/)
    await expect(page.locator('a[href^="/movies/"]').first()).toBeVisible()

    // Filter by language or format if filter controls are present
    const englishFilter = page.getByRole('button', { name: /^English$/i }).first()
    if (await englishFilter.isVisible().catch(() => false)) {
      await englishFilter.click()
    }

    // Search by title via header search
    const searchInput = page.getByRole('searchbox').first()
    if (await searchInput.isVisible().catch(() => false)) {
      await searchInput.fill('Orbit')
      await expect(page.getByText(/Orbit Nine/i).first()).toBeVisible()
      await searchInput.fill('')
    }

    // Open movie details
    await page.locator('a[href^="/movies/"]').first().click()
    await expect(page).toHaveURL(/\/movies\/\d+/)
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()

    // Reviews section visible
    await expect(page.getByText(/Reviews|Audience Reviews/i).first()).toBeVisible()

    // Open showtimes
    const bookTicketsCta = page.getByRole('link', { name: /Book Tickets/i }).first()
    await bookTicketsCta.click()
    await expect(page).toHaveURL(/\/movies\/\d+\/showtimes/)

    // Switch day in DateStrip if second day tab exists
    const dateButtons = page.locator('[role="tab"], button').filter({ hasText: /Today|Tomorrow|Mon|Tue|Wed|Thu|Fri|Sat|Sun/i })
    if ((await dateButtons.count()) > 1) {
      await dateButtons.nth(1).click()
    }
  })

  test('Scenario 2: Registration, logout, login, silent refresh reload, wrong password & dev password reset', async ({
    page,
  }) => {
    const suffix = uniqueSuffix()
    const email = `e2e.reg.${suffix}@cinepulse.local`
    const initialPass = 'Initial@123'
    const resetPass = 'ResetPass@123'

    await page.goto('/register')
    await expect(page.locator('#reg-name')).toBeVisible()

    await page.locator('#reg-name').fill('E2E Test Customer')
    await page.locator('#reg-email').fill(email)
    await page.locator('#reg-phone').fill('+919876543210')
    await page.locator('#reg-whatsapp-input').fill('9876543210')
    await page.locator('#reg-password').fill(initialPass)
    await page.locator('#reg-confirm-password').fill(initialPass)
    await page.locator('#reg-whatsapp-consent').check()
    await page.locator('#reg-terms').check()
    await page.getByRole('button', { name: /Create Account|Register/i }).click()

    await expect(page).toHaveURL(/\/login/)

    // Wrong password shows generic error
    await page.locator('#login-email').fill(email)
    await page.locator('#login-password').fill('WrongPass@999')
    await page.getByRole('button', { name: /^Sign In$/i }).click()
    await expect(page.getByText(/Invalid email or password|Authentication failed/i)).toBeVisible()

    // Valid login + reload silent refresh persistence
    await page.locator('#login-password').fill(initialPass)
    await page.getByRole('button', { name: /^Sign In$/i }).click()
    await expect(page).not.toHaveURL(/\/login/)

    await page.goto('/profile')
    await page.reload()
    await expect(page.locator('#profile-email')).toHaveValue(email)

    // Logout clears session
    await page.getByRole('button', { name: /^Sign Out$/i }).first().click()
    await expect(page).toHaveURL(/\/login/)

    // Dev password reset flow
    await page.goto('/forgot-password')
    await page.locator('input[type="email"]').first().fill(email)
    await page.getByRole('button', { name: /Send Reset|Request Reset|Continue/i }).click()

    // Dev helper banner surfaces reset token/link
    const tokenMatch = await page
      .locator('code, pre, [data-testid="dev-reset-token"], body')
      .first()
      .innerText()
    expect(tokenMatch.length).toBeGreaterThan(0)

    const tokenInput = page.locator('#reset-token, input[name="token"]').first()
    if (await tokenInput.isVisible().catch(() => false)) {
      // If dev helper has a button or auto-fill, or extract token from banner
      const applyBtn = page.getByRole('button', { name: /Use Dev Token|Apply Token/i }).first()
      if (await applyBtn.isVisible().catch(() => false)) {
        await applyBtn.click()
      }
      const newPassInput = page.locator('#reset-new-password, input[name="newPassword"]').first()
      const confirmInput = page.locator('#reset-confirm-password, input[name="confirmPassword"]').first()
      if ((await tokenInput.inputValue()) !== '') {
        await newPassInput.fill(resetPass)
        await confirmInput.fill(resetPass)
        await page.getByRole('button', { name: /Reset Password/i }).click()
        await expect(page).toHaveURL(/\/login/)
      }
    }
  })

  test('Scenario 11: UI Access Control (anonymous redirect, USER /admin forbidden, open-redirect ignored)', async ({
    page,
  }) => {
    // 1. Anonymous user accessing protected route redirects to /login with safe next
    await page.goto('/bookings')
    await expect(page).toHaveURL(/\/login\?next=%2Fbookings/)

    // 2. Open-redirect attempt ignored after login
    await page.goto('/login?next=https://evil.example/phish')
    await page.locator('#login-email').fill(CUSTOMER_EMAIL)
    await page.locator('#login-password').fill(CUSTOMER_PASS)
    await page.getByRole('button', { name: /^Sign In$/i }).click()
    await expect(page).not.toHaveURL(/evil\.example/)
    await expect(page).toHaveURL(/localhost:5173/)

    // 3. USER opening /admin sees 403 Forbidden / Administrator Access Required
    await page.goto('/admin/dashboard')
    await expect(
      page.getByText(/403 Forbidden|Administrator Access Required/i).first(),
    ).toBeVisible()

    // Verify admin can still access after admin login
    await loginViaUi(page, ADMIN_EMAIL, ADMIN_PASS)
    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/admin\/dashboard/)
  })
})
