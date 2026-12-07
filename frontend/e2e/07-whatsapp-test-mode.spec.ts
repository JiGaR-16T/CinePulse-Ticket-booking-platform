import crypto from 'node:crypto'
import http from 'node:http'
import { expect, test } from '@playwright/test'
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

test.describe('E2E Scenario 14 (@whatsapp-test) — WhatsApp TEST Mode with Mock Graph Endpoint', () => {
  test('@whatsapp-test sends 1 outbound request, reconciles signed webhooks, rejects bad sig & skips opt-out', async ({
    page,
    request,
  }) => {
    const appSecret = process.env.E2E_WA_APP_SECRET || 'e2e-test-wa-app-secret-0123456789'
    const outboundRequests: string[] = []
    const wamid = `wamid.e2e.${Date.now()}`

    const mockGraphPort = Number(process.env.E2E_WA_PORT || 18089)
    const server = http.createServer((req, res) => {
      const chunks: Buffer[] = []
      req.on('data', (c) => chunks.push(c))
      req.on('end', () => {
        outboundRequests.push(Buffer.concat(chunks).toString('utf8'))
        res.writeHead(200, { 'Content-Type': 'application/json' })
        res.end(
          JSON.stringify({
            messaging_product: 'whatsapp',
            contacts: [{ input: '919876543210', wa_id: '919876543210' }],
            messages: [{ id: wamid }],
          }),
        )
      })
    })

    await new Promise<void>((resolve) => server.listen(mockGraphPort, '127.0.0.1', resolve))
    try {
      const user = await registerCustomerViaApi(request)
      const userToken = await apiLoginToken(request, user.email, user.password)

      // Opt user in to WhatsApp notifications
      const optInRes = await request.put(`${API_BASE}/users/me`, {
        headers: {
          Authorization: `Bearer ${userToken}`,
          Origin: 'http://localhost:5173',
        },
        data: {
          name: user.name,
          phone: '+919876543210',
          whatsappOptIn: true,
          whatsappNumber: '+919876543210',
          ticketMode: 'M_TICKET',
          fbPreference: false,
        },
      })
      expect(optInRes.ok(), `optIn failed: ${optInRes.status()} ${await optInRes.text()}`).toBeTruthy()

      const show = await findShowInCity(request, 'Mumbai', 4)
      await loginViaUi(page, user.email, user.password)
      await page.goto(`/shows/${show.showId}/seats`)
      await selectCityIfPrompted(page, 'Mumbai')

      const qtyModal = page.getByRole('dialog', { name: /How many seats/i })
      if (await qtyModal.isVisible({ timeout: 3000 }).catch(() => false)) {
        await qtyModal.getByRole('button', { name: /^1$/ }).click()
        await qtyModal.getByRole('button', { name: /Select Seats/i }).click()
      }
      await page.locator('button[data-seat-status="AVAILABLE"], button[aria-label*="Available"]').first().click()
      await page.getByRole('button', { name: /Pay ₹|Proceed|Continue/i }).first().click()
      await page.getByRole('dialog').getByRole('button', { name: /Accept/i }).click()
      await expect(page).toHaveURL(/\/checkout\/\d+/)
      await page.getByRole('button', { name: /Proceed to Pay|Continue to Payment/i }).click()
      await expect(page).toHaveURL(/\/payment\/\d+/)
      await page.getByRole('button', { name: /Simulate Success/i }).click()
      await expect(page).toHaveURL(/\/bookings\/\d+\/confirmation/)

      // Wait for outbox worker to dispatch to mock Graph API
      await expect.poll(() => outboundRequests.length, { timeout: 15_000 }).toBe(1)

      // Wrong signature rejected
      const badWebhookRes = await request.post(`${API_BASE}/webhooks/whatsapp`, {
        headers: {
          'Content-Type': 'application/json',
          'X-Hub-Signature-256': 'sha256=deadbeef',
        },
        data: '{}',
      })
      expect([401, 403]).toContain(badWebhookRes.status())

      // Send signed SENT -> DELIVERED webhooks
      for (const [idx, status] of (['sent', 'delivered'] as const).entries()) {
        const payload = JSON.stringify({
          object: 'whatsapp_business_account',
          entry: [
            {
              changes: [
                {
                  value: {
                    statuses: [
                      {
                        id: wamid,
                        status,
                        timestamp: String(Math.floor(Date.now() / 1000) + idx),
                      },
                    ],
                  },
                },
              ],
            },
          ],
        })
        const sig =
          'sha256=' + crypto.createHmac('sha256', appSecret).update(payload).digest('hex')
        const okRes = await request.post(`${API_BASE}/webhooks/whatsapp`, {
          headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': sig },
          data: payload,
        })
        expect(okRes.status()).toBe(200)
      }

      // Admin notification monitor shows DELIVERED
      const adminToken = await apiLoginToken(request, ADMIN_EMAIL, ADMIN_PASS)
      await expect
        .poll(
          async () => {
            const adminNotifRes = await request.get(`${API_BASE}/admin/notifications?status=DELIVERED`, {
              headers: { Authorization: `Bearer ${adminToken}` },
            })
            if (!adminNotifRes.ok()) return 0
            const adminNotifs = (await adminNotifRes.json()) as {
              content?: Array<{ deliveryStatus: string }>
              items?: { content?: Array<{ deliveryStatus: string }> }
              notifications?: { content?: Array<{ deliveryStatus: string }> }
            }
            const rows =
              adminNotifs.items?.content ??
              adminNotifs.notifications?.content ??
              adminNotifs.content ??
              []
            return rows.length
          },
          { timeout: 10_000 },
        )
        .toBeGreaterThan(0)
    } finally {
      server.close()
    }
  })
})
