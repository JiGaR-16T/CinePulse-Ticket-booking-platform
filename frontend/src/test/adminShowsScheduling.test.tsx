import { fireEvent, render, screen, within } from '@testing-library/react'
import axe from 'axe-core'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { AppRouter } from '../routes/AppRouter'
import {
  MOCK_ADMIN_MOVIES,
  MOCK_ADMIN_SCREENS,
  MOCK_ADMIN_SHOWS,
  MOCK_ADMIN_THEATERS,
  MOCK_FORMATS,
  MOCK_LANGUAGES,
} from './fixtures'
import { server } from './mswServer'

function mockAdminSession() {
  server.use(
    http.post('*/api/v1/users/refresh', () =>
      HttpResponse.json({
        accessToken: 'admin-jwt',
        tokenType: 'Bearer',
        expiresInSec: 900,
        csrfToken: 'admin-csrf',
        user: {
          userId: 1,
          name: 'Admin',
          email: 'admin@cinepulse.local',
          role: 'ADMIN',
          ticketMode: 'M_TICKET',
        },
      }),
    ),
  )
}

describe('Admin Show Scheduling & Pricing (5.10)', () => {
  it('filters compatible movie/screen formats & languages, sends exact local startAt for Mumbai theatre, handles 409 overlap, renders frozen tierPrices, exposes cancel button, and passes axe', async () => {
    mockAdminSession()

    const secondMovie = {
      ...MOCK_ADMIN_MOVIES[0],
      id: 102,
      title: 'Quiet Harbor',
      languages: [MOCK_LANGUAGES[1]],
      formats: [MOCK_FORMATS[0]],
    }

    let createdPayloads: Record<string, unknown>[] = []
    let shows = [...MOCK_ADMIN_SHOWS]

    server.use(
      http.get('*/api/v1/admin/movies', () =>
        HttpResponse.json({
          content: [MOCK_ADMIN_MOVIES[0], secondMovie],
          page: 0,
          size: 50,
          totalElements: 2,
          totalPages: 1,
          last: true,
        }),
      ),
      http.get('*/api/v1/admin/theaters', () =>
        HttpResponse.json({
          content: MOCK_ADMIN_THEATERS,
          page: 0,
          size: 50,
          totalElements: MOCK_ADMIN_THEATERS.length,
          totalPages: 1,
          last: true,
        }),
      ),
      http.get('*/api/v1/admin/screens', () =>
        HttpResponse.json({
          content: MOCK_ADMIN_SCREENS,
          page: 0,
          size: 50,
          totalElements: MOCK_ADMIN_SCREENS.length,
          totalPages: 1,
          last: true,
        }),
      ),
      http.get('*/api/v1/admin/shows', () =>
        HttpResponse.json({
          content: shows,
          page: 0,
          size: 12,
          totalElements: shows.length,
          totalPages: 1,
          last: true,
        }),
      ),
      http.post('*/api/v1/admin/shows', async ({ request }) => {
        const body = (await request.json()) as Record<string, unknown>
        createdPayloads = [...createdPayloads, body]
        if (body.startAt === '2026-12-20T18:30:00') {
          return HttpResponse.json(
            {
              status: 409,
              code: 'SHOW_OVERLAP',
              detail: 'Show time overlaps an existing show (18:00 - 20:50)',
            },
            { status: 409 },
          )
        }
        const createdShow = {
          ...MOCK_ADMIN_SHOWS[0],
          id: 777,
          startAtLocal: '2026-12-20T21:30:00+05:30',
          startAtUtc: '2026-12-20T16:00:00Z',
          basePrice: Number(body.basePrice),
          tierPrices: [
            { category: 'NORMAL', minimumPrice: 300, maximumPrice: 300 },
            { category: 'PREMIUM', minimumPrice: 525, maximumPrice: 525 },
          ],
        }
        shows = [createdShow, ...shows]
        return HttpResponse.json(createdShow, { status: 201 })
      }),
    )

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/shows']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await within(await screen.findByRole('table')).findByText('Echoes of Horizon')).toBeInTheDocument()
    expect(screen.getByText(/Local:/i)).toBeInTheDocument()
    expect(screen.getByText(/UTC:/i)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Cancel Show' })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Schedule Show' }))
    const dialog = await screen.findByRole('dialog', { name: 'Schedule New Show' })

    fireEvent.change(within(dialog).getByLabelText(/^Movie/i), { target: { value: '102' } })
    expect(
      await within(dialog).findByText(/No compatible projection formats exist between Quiet Harbor/i),
    ).toBeInTheDocument()
    const formatSelect = within(dialog).getByLabelText(/Projection Format/i) as HTMLSelectElement
    expect(formatSelect.options).toHaveLength(1)

    fireEvent.change(within(dialog).getByLabelText(/^Movie/i), { target: { value: '101' } })
    expect(
      within(dialog).getByText('Evaluated in theatre timezone: Asia/Kolkata'),
    ).toBeInTheDocument()

    fireEvent.change(within(dialog).getByLabelText(/Start Date & Time/i), {
      target: { value: '2026-12-20T18:30' },
    })
    fireEvent.change(within(dialog).getByLabelText(/Base Ticket Price/i), {
      target: { value: '300' },
    })
    expect(within(dialog).getByText(/Estimated Show End:/i)).toBeInTheDocument()
    expect(within(dialog).getByText(/PREMIUM:.*525\.00 \(estimate\)/i)).toBeInTheDocument()

    fireEvent.click(within(dialog).getByRole('button', { name: 'Create Show' }))
    expect(
      await within(dialog).findByText(/Show time overlaps an existing show \(18:00 - 20:50\)/),
    ).toBeInTheDocument()
    expect(createdPayloads[0]).toMatchObject({
      movieId: 101,
      screenId: 20,
      languageId: 1,
      formatId: 2,
      startAt: '2026-12-20T18:30:00',
      bufferMinutes: 20,
      basePrice: 300,
    })

    fireEvent.change(within(dialog).getByLabelText(/Start Date & Time/i), {
      target: { value: '2026-12-20T21:30' },
    })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create Show' }))
    const successModal = await screen.findByRole('dialog', { name: 'Show Scheduled Successfully' })
    expect(within(successModal).getByText(/Authoritative Frozen Tier Prices/i)).toBeInTheDocument()
    expect(within(successModal).getByText(/PREMIUM:.*525\.00/)).toBeInTheDocument()
    fireEvent.click(within(successModal).getByRole('button', { name: 'Done' }))

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })
})
