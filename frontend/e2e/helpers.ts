import { expect, type Page, type APIRequestContext } from '@playwright/test'

export const API_BASE = process.env.E2E_API_BASE || 'http://127.0.0.1:8080/api/v1'
export const ADMIN_EMAIL = 'admin@cinepulse.local'
export const ADMIN_PASS = 'Admin@12345'
export const CUSTOMER_EMAIL = 'aarav@cinepulse.local'
export const CUSTOMER_PASS = 'User@12345'

export function uniqueSuffix(): string {
  return `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`
}

export async function selectCityIfPrompted(page: Page, cityName = 'Mumbai') {
  const modal = page.getByRole('dialog', { name: /Select Your City/i })
  if (!(await modal.isVisible({ timeout: 3000 }).catch(() => false))) {
    const chooseBtn = page.getByRole('button', { name: /Choose city/i }).first()
    if (
      (await chooseBtn.count()) > 0 &&
      (await chooseBtn.isVisible({ timeout: 500 }).catch(() => false)) &&
      !(await modal.isVisible().catch(() => false))
    ) {
      const label = (await chooseBtn.innerText().catch(() => '')).trim()
      if (/Select City/i.test(label) && !(await modal.isVisible().catch(() => false))) {
        await chooseBtn.click({ timeout: 2000 }).catch(() => {})
      }
    }
  }
  if (await modal.isVisible({ timeout: 3000 }).catch(() => false)) {
    await modal.getByRole('button', { name: new RegExp(cityName, 'i') }).first().click()
    await expect(modal).toBeHidden()
  }
}

export async function loginViaUi(page: Page, email: string, password: string) {
  await page.goto('/login')
  await selectCityIfPrompted(page, 'Mumbai')
  await page.locator('#login-email').fill(email)
  await page.locator('#login-password').fill(password)
  await page.getByRole('button', { name: /^Sign In$/i }).click()
  await expect(page).not.toHaveURL(/\/login/)
}

export async function adminLoginViaUi(page: Page, email = ADMIN_EMAIL, password = ADMIN_PASS) {
  await page.goto('/admin/login')
  await page.locator('#admin-login-email, #login-email').first().fill(email)
  await page.locator('#admin-login-password, #login-password').first().fill(password)
  await page.getByRole('button', { name: /Sign In/i }).click()
  await expect(page).toHaveURL(/\/admin\/dashboard/)
}

export async function apiLoginToken(
  request: APIRequestContext,
  email: string,
  password: string,
): Promise<string> {
  const res = await request.post(`${API_BASE}/users/login`, {
    headers: { Origin: 'http://localhost:5173' },
    data: { email, password },
  })
  expect(res.ok(), `API login failed for ${email}: ${res.status()}`).toBeTruthy()
  const json = (await res.json()) as { accessToken: string }
  return json.accessToken
}

export async function registerCustomerViaApi(
  request: APIRequestContext,
  opts?: { name?: string; email?: string; password?: string; phone?: string },
) {
  const suffix = uniqueSuffix()
  const email = opts?.email ?? `e2e.${suffix}@cinepulse.local`
  const password = opts?.password ?? 'TestPass@123'
  const name = opts?.name ?? `E2E User ${suffix}`
  const res = await request.post(`${API_BASE}/users/register`, {
    headers: { Origin: 'http://localhost:5173' },
    data: {
      name,
      email,
      password,
      phone: opts?.phone ?? '+919876543210',
      whatsappNumber: opts?.phone ?? '+919876543210',
      whatsappOptIn: true,
    },
  })
  expect(res.status(), `Register failed: ${await res.text()}`).toBe(201)
  return { email, password, name }
}

export async function findShowInCity(
  request: APIRequestContext,
  cityName = 'Mumbai',
  minAvailableSeats = 4,
  startDayOffset = 0,
): Promise<{ cityId: number; movieId: number; showId: number; movieTitle: string }> {
  const citiesRes = await request.get(`${API_BASE}/cities`)
  expect(citiesRes.ok()).toBeTruthy()
  const cities = (await citiesRes.json()) as Array<{ id: number; name: string }>
  const city = cities.find((c) => c.name.toLowerCase() === cityName.toLowerCase()) ?? cities[0]
  expect(city).toBeTruthy()

  const moviesRes = await request.get(
    `${API_BASE}/movies/filter?cityId=${city.id}&status=NOW_SHOWING&page=0&size=20&sort=POPULARITY`,
  )
  expect(moviesRes.ok()).toBeTruthy()
  const moviesPage = (await moviesRes.json()) as {
    content: Array<{ id: number; title: string }>
  }

  for (const movie of moviesPage.content) {
    for (let dayOffset = startDayOffset; dayOffset < startDayOffset + 4; dayOffset++) {
      const d = new Date(Date.now() + dayOffset * 86_400_000)
      const dateStr = d.toISOString().slice(0, 10)
      const showsRes = await request.get(
        `${API_BASE}/shows/movie/${movie.id}/grouped?cityId=${city.id}&date=${dateStr}`,
      )
      if (!showsRes.ok()) continue
      const theaters = (await showsRes.json()) as Array<{
        shows?: Array<{ showId: number; availableSeats?: number }>
      }>
      for (const t of theaters) {
        for (const s of t.shows ?? []) {
          if ((s.availableSeats ?? 10) >= minAvailableSeats) {
            return { cityId: city.id, movieId: movie.id, showId: s.showId, movieTitle: movie.title }
          }
        }
      }
    }
  }
  throw new Error(`No bookable show with >= ${minAvailableSeats} seats found in ${cityName}`)
}
