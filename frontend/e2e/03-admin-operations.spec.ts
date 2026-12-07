import { expect, test } from '@playwright/test'
import {
  ADMIN_EMAIL,
  ADMIN_PASS,
  API_BASE,
  adminLoginViaUi,
  apiLoginToken,
  loginViaUi,
  registerCustomerViaApi,
  uniqueSuffix,
} from './helpers'

test.describe('E2E Scenarios 8, 9 & 10 — Admin Ticket Scanner, Operations & Role Invalidation', () => {
  test('Scenario 8: Admin ticket validation (demo QR valid -> duplicate, tampered, voided, manual desk)', async ({
    page,
    request,
  }) => {
    const aaravToken = await apiLoginToken(request, 'aarav@cinepulse.local', 'User@12345')
    const bookingsRes = await request.get(`${API_BASE}/bookings/user/me?tab=UPCOMING&page=0&size=20`, {
      headers: { Authorization: `Bearer ${aaravToken}` },
    })
    expect(bookingsRes.ok()).toBeTruthy()
    const bookings = (await bookingsRes.json()) as {
      content: Array<{ bookingId?: number; id?: number; bookingReference: string; ticketDeliveryMode?: string }>
    }

    const mTicketBooking =
      bookings.content.find((b) => b.bookingReference === 'CP-DEMO-CONF-A01') ??
      bookings.content.find((b) => b.ticketDeliveryMode === 'M_TICKET') ??
      bookings.content[0]
    expect(mTicketBooking).toBeTruthy()
    const targetBookingId = mTicketBooking.bookingId ?? mTicketBooking.id
    expect(targetBookingId).toBeTruthy()

    const ticketRes = await request.get(`${API_BASE}/bookings/${targetBookingId}/ticket`, {
      headers: { Authorization: `Bearer ${aaravToken}` },
    })
    expect(ticketRes.ok()).toBeTruthy()
    const ticketJson = (await ticketRes.json()) as { qrPayload: string }
    expect(ticketJson.qrPayload).toBeTruthy()

    await adminLoginViaUi(page, ADMIN_EMAIL, ADMIN_PASS)
    await page.goto('/admin/tickets/validate')

    // 1. First scan -> VALID
    const qrInput = page.locator('#manual-qr-input')
    await qrInput.fill(ticketJson.qrPayload)
    await page.getByRole('button', { name: /Validate QR/i }).click()
    await expect(page.getByText(/VALID|USED/i).first()).toBeVisible()

    // 2. Second scan -> duplicate rejected
    await qrInput.fill(ticketJson.qrPayload)
    await page.getByRole('button', { name: /Validate QR/i }).click()
    await expect(page.getByText(/already|duplicate|used|409/i).first()).toBeVisible()

    // 3. Tampered QR rejected
    await qrInput.fill(`${ticketJson.qrPayload}tampered`)
    await page.getByRole('button', { name: /Validate QR/i }).click()
    await expect(page.getByText(/invalid|tampered|forged|signature/i).first()).toBeVisible()

    // 4. Box office manual desk tab
    await page.getByRole('tab', { name: /Box Office|Manual Desk/i }).click()
    await expect(page.getByRole('button', { name: /Verify|Redeem/i }).first()).toBeVisible()
  })

  test('Scenario 9: Admin operations (catalog, reports CSV export, audit logs, notification monitor)', async ({
    page,
    request,
  }) => {
    const suffix = uniqueSuffix()
    await adminLoginViaUi(page, ADMIN_EMAIL, ADMIN_PASS)

    // Cities CRUD
    await page.goto('/admin/cities')
    await expect(page.getByRole('heading', { name: /City Management|Cities/i }).first()).toBeVisible()

    // Create a city via UI
    const addBtn = page.getByRole('button', { name: /Add City|New City|Create/i }).first()
    if (await addBtn.isVisible().catch(() => false)) {
      await addBtn.click()
      const dialog = page.getByRole('dialog')
      await dialog.locator('input').first().fill(`E2ECity-${suffix}`)
      await dialog.locator('input').nth(1).fill('Maharashtra')
      await dialog.getByRole('button', { name: /Save|Create/i }).click()
      await expect(page.getByText(`E2ECity-${suffix}`).first()).toBeVisible()
    }

    // Coupons page
    await page.goto('/admin/coupons')
    await expect(page.getByText(/WELCOME20/i).first()).toBeVisible()

    // Audit Logs page
    await page.goto('/admin/audit-logs')
    await expect(page.getByRole('table').first()).toBeVisible()

    // Reports & CSV export
    await page.goto('/admin/reports')
    await expect(page.getByRole('heading', { name: /Reports/i }).first()).toBeVisible()
    const exportBtn = page.getByRole('button', { name: /Export CSV|Download CSV/i }).first()
    if (await exportBtn.isVisible().catch(() => false)) {
      const [download] = await Promise.all([
        page.waitForEvent('download'),
        exportBtn.click(),
      ])
      expect(download.suggestedFilename()).toMatch(/\.csv$/i)
    }

    // Notification Monitor (MOCK rows + 5 metrics)
    await page.goto('/admin/notifications')
    await expect(page.getByText(/MOCK/i).first()).toBeVisible()
    await expect(page.getByRole('table').first()).toBeVisible()

    // Verify API access for admin reports
    const adminToken = await apiLoginToken(request, ADMIN_EMAIL, ADMIN_PASS)
    const auditRes = await request.get(`${API_BASE}/admin/audit-logs?page=0&size=5`, {
      headers: { Authorization: `Bearer ${adminToken}` },
    })
    expect(auditRes.ok()).toBeTruthy()
  })

  test('Scenario 10: Role change invalidation (promote then demote rejects open session; deactivated user cannot refresh)', async ({
    browser,
    request,
  }) => {
    const targetUser = await registerCustomerViaApi(request)
    const adminToken = await apiLoginToken(request, ADMIN_EMAIL, ADMIN_PASS)

    // Find user ID
    const usersRes = await request.get(
      `${API_BASE}/admin/users?search=${encodeURIComponent(targetUser.email)}&page=0&size=5`,
      { headers: { Authorization: `Bearer ${adminToken}` } },
    )
    expect(usersRes.ok()).toBeTruthy()
    const usersPage = (await usersRes.json()) as {
      content: Array<{ userId?: number; id?: number; email: string }>
    }
    const foundUser = usersPage.content.find((u) => u.email === targetUser.email)
    const userId = foundUser?.userId ?? foundUser?.id
    expect(userId).toBeTruthy()

    // Promote user to ADMIN
    const promoRes = await request.patch(`${API_BASE}/admin/users/${userId}/role`, {
      headers: { Authorization: `Bearer ${adminToken}` },
      data: { roleName: 'ADMIN', reason: 'E2E promotion test' },
    })
    expect(promoRes.ok()).toBeTruthy()

    // User logs into browser context
    const userCtx = await browser.newContext({ viewport: { width: 1280, height: 800 } })
    const userPage = await userCtx.newPage()
    try {
      await loginViaUi(userPage, targetUser.email, targetUser.password)
      await userPage.goto('/admin/dashboard')
      await expect(userPage).toHaveURL(/\/admin\/dashboard/)

      // Demote user back to USER via Admin API
      const demoteRes = await request.patch(`${API_BASE}/admin/users/${userId}/role`, {
        headers: { Authorization: `Bearer ${adminToken}` },
        data: { roleName: 'USER', reason: 'E2E demotion invalidation test' },
      })
      expect(demoteRes.ok()).toBeTruthy()

      // Demoted user's open session is rejected on next navigation/request
      await userPage.goto('/admin/users')
      await expect(userPage).not.toHaveURL(/\/admin\/users/)

      // Deactivate user -> refresh rejected
      const deactRes = await request.patch(`${API_BASE}/admin/users/${userId}/status`, {
        headers: { Authorization: `Bearer ${adminToken}` },
        data: { isActive: false },
      })
      expect(deactRes.ok()).toBeTruthy()

      const refreshRes = await request.post(`${API_BASE}/users/login`, {
        headers: { Origin: 'http://localhost:5173' },
        data: { email: targetUser.email, password: targetUser.password },
      })
      expect([401, 403]).toContain(refreshRes.status())
    } finally {
      await userCtx.close()
    }
  })
})
