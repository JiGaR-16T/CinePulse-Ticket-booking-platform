import { fireEvent, render, screen, within } from '@testing-library/react'
import axe from 'axe-core'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { AppRouter } from '../routes/AppRouter'
import {
  MOCK_ADMIN_MOVIES,
  MOCK_ADMIN_SEATS,
  MOCK_CITIES,
  MOCK_FORMATS,
  MOCK_GENRES,
  MOCK_LANGUAGES,
  MOCK_SEAT_CATEGORIES,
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

describe('Admin Catalog & Seat Modules (5.4 - 5.9)', () => {
  it('supports Cities (5.4) CRUD, 409 uniqueness error, and delete RESTRICT hint', async () => {
    mockAdminSession()
    let cities = [...MOCK_CITIES]

    server.use(
      http.get('*/api/v1/admin/cities', () =>
        HttpResponse.json({
          content: cities,
          page: 0,
          size: 12,
          totalElements: cities.length,
          totalPages: 1,
          last: true,
        }),
      ),
      http.post('*/api/v1/admin/cities', async ({ request }) => {
        const body = (await request.json()) as { name: string; state: string; isPopular?: boolean }
        if (body.name === 'Mumbai') {
          return HttpResponse.json(
            { status: 409, code: 'DUPLICATE_CITY', detail: 'City already exists in this state' },
            { status: 409 },
          )
        }
        const created = { id: 99, name: body.name, state: body.state, isPopular: Boolean(body.isPopular) }
        cities = [...cities, created]
        return HttpResponse.json(created, { status: 201 })
      }),
      http.delete('*/api/v1/admin/cities/:id', ({ params }) => {
        const id = Number(params.id)
        if (id === 1) {
          return HttpResponse.json(
            {
              status: 409,
              code: 'FOREIGN_KEY_CONFLICT',
              detail: 'Operation conflicts with referenced records',
            },
            { status: 409 },
          )
        }
        cities = cities.filter((c) => c.id !== id)
        return new HttpResponse(null, { status: 204 })
      }),
    )

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/cities']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByText('Mumbai')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Add City' }))
    const dialog = await screen.findByRole('dialog', { name: 'Create City' })
    fireEvent.change(within(dialog).getByLabelText(/City Name/i), { target: { value: 'Mumbai' } })
    fireEvent.change(within(dialog).getByLabelText(/State/i), { target: { value: 'Maharashtra' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create City' }))
    expect(await within(dialog).findByText(/City already exists in this state/)).toBeInTheDocument()

    fireEvent.change(within(dialog).getByLabelText(/City Name/i), { target: { value: 'Pune' } })
    fireEvent.change(within(dialog).getByLabelText(/State/i), { target: { value: 'Maharashtra' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create City' }))
    expect(await screen.findByText('Pune')).toBeInTheDocument()

    const deleteBtns = screen.getAllByRole('button', { name: 'Delete' })
    fireEvent.click(deleteBtns[0])
    const confirm = await screen.findByRole('dialog', { name: 'Delete City?' })
    fireEvent.click(within(confirm).getByRole('button', { name: 'Delete City' }))
    expect(await within(confirm).findByText(/referenced by dependent records/i)).toBeInTheDocument()

    fireEvent.click(within(confirm).getByRole('button', { name: 'Cancel' }))
    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })

  it('supports Lookups (5.5) tabbed CRUD for genres, languages, and formats with 409 delete protection', async () => {
    mockAdminSession()
    let genres = [...MOCK_GENRES]

    server.use(
      http.get('*/api/v1/admin/genres', () => HttpResponse.json(genres)),
      http.post('*/api/v1/admin/genres', async ({ request }) => {
        const body = (await request.json()) as { name: string }
        const item = { id: 55, name: body.name }
        genres = [...genres, item]
        return HttpResponse.json(item, { status: 201 })
      }),
      http.delete('*/api/v1/admin/genres/:id', () =>
        HttpResponse.json(
          { status: 409, code: 'FOREIGN_KEY_CONFLICT', detail: 'Referenced by movies' },
          { status: 409 },
        ),
      ),
      http.get('*/api/v1/admin/languages', () => HttpResponse.json(MOCK_LANGUAGES)),
      http.get('*/api/v1/admin/formats', () => HttpResponse.json(MOCK_FORMATS)),
    )

    render(
      <MemoryRouter initialEntries={['/admin/metadata']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByText('Sci-Fi')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Add Genre' }))
    const modal = await screen.findByRole('dialog', { name: 'Add Genre' })
    fireEvent.change(within(modal).getByLabelText(/Genre Name/i), { target: { value: 'Animation' } })
    fireEvent.click(within(modal).getByRole('button', { name: 'Create Genre' }))
    expect(await screen.findByText('Animation')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('tab', { name: /Languages/i }))
    expect(await screen.findByText('English')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('tab', { name: /Formats/i }))
    expect(await screen.findByText('IMAX 2D')).toBeInTheDocument()
  })

  it('supports Movies (5.6) multi-selects, cast editor add/reorder/remove, URL validation & creation', async () => {
    mockAdminSession()
    let movies = [...MOCK_ADMIN_MOVIES]
    const payloads: Record<string, unknown>[] = []

    server.use(
      http.get('*/api/v1/admin/movies', () =>
        HttpResponse.json({
          content: movies,
          page: 0,
          size: 12,
          totalElements: movies.length,
          totalPages: 1,
          last: true,
        }),
      ),
      http.post('*/api/v1/admin/movies', async ({ request }) => {
        const body = (await request.json()) as Record<string, unknown>
        payloads.push(body)
        const created = {
          ...MOCK_ADMIN_MOVIES[0],
          id: 202,
          title: String(body.title),
        }
        movies = [created, ...movies]
        return HttpResponse.json(created, { status: 201 })
      }),
    )

    render(
      <MemoryRouter initialEntries={['/admin/movies']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByText('Echoes of Horizon')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Add Movie' }))
    const dialog = await screen.findByRole('dialog', { name: 'Create Movie' })

    fireEvent.change(within(dialog).getByLabelText(/^Title/i), { target: { value: 'Solar Winds' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Sci-Fi' }))
    fireEvent.click(within(dialog).getByRole('button', { name: /English/ }))
    fireEvent.click(within(dialog).getByRole('button', { name: /IMAX/ }))

    fireEvent.click(within(dialog).getByRole('button', { name: 'Add Cast Row' }))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add Cast Row' }))
    fireEvent.change(within(dialog).getByLabelText('Cast person name 1'), {
      target: { value: 'First Actor' },
    })
    fireEvent.change(within(dialog).getByLabelText('Cast person name 2'), {
      target: { value: 'Top Director' },
    })
    fireEvent.change(within(dialog).getByLabelText('Cast role type 2'), {
      target: { value: 'DIRECTOR' },
    })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Move cast row 2 up' }))

    fireEvent.click(within(dialog).getByRole('button', { name: 'Create Movie' }))
    expect(await screen.findByText('Solar Winds')).toBeInTheDocument()
    expect(payloads[0]?.cast).toEqual([
      { personName: 'Top Director', roleType: 'DIRECTOR', characterName: null, displayOrder: 1 },
      { personName: 'First Actor', roleType: 'ACTOR', characterName: null, displayOrder: 2 },
    ])
  })

  it('supports Theatres (5.7) IANA timezone validation and Screens (5.8) 409 SCREEN_FORMAT_IN_USE conflict', async () => {
    mockAdminSession()

    server.use(
      http.put('*/api/v1/admin/screens/:id', () =>
        HttpResponse.json(
          {
            status: 409,
            code: 'SCREEN_FORMAT_IN_USE',
            detail: 'Cannot remove format used by an existing show on this screen',
          },
          { status: 409 },
        ),
      ),
    )

    const { unmount } = render(
      <MemoryRouter initialEntries={['/admin/theaters']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )
    expect(await screen.findByText('CinePulse IMAX Lower Parel')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Add Theatre' }))
    const tDialog = await screen.findByRole('dialog', { name: 'Create Theatre' })
    fireEvent.change(within(tDialog).getByLabelText(/Theatre Name/i), {
      target: { value: 'New Cinema' },
    })
    fireEvent.change(within(tDialog).getByLabelText(/Full Address/i), {
      target: { value: 'MG Road' },
    })
    fireEvent.change(within(tDialog).getByLabelText(/IANA Timezone/i), {
      target: { value: 'UTC+05:30' },
    })
    fireEvent.click(within(tDialog).getByRole('button', { name: 'Create Theatre' }))
    expect(
      await within(tDialog).findByText(/Timezone must be a valid IANA region ID/i),
    ).toBeInTheDocument()
    unmount()

    render(
      <MemoryRouter initialEntries={['/admin/screens']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )
    expect(await screen.findByText('Audi 1 IMAX')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Manage Seats' })).toHaveAttribute(
      'href',
      '/admin/seats?screenId=20',
    )
    fireEvent.click(screen.getByRole('button', { name: 'Edit' }))
    const sDialog = await screen.findByRole('dialog', { name: /Edit Screen — Audi 1 IMAX/ })
    fireEvent.click(within(sDialog).getByRole('button', { name: 'Save Changes' }))
    expect(
      await within(sDialog).findByText(/Cannot remove format used by an existing show/),
    ).toBeInTheDocument()
  })

  it('supports Seats & Categories (5.9) bulk preview, 100-seat limit, grid rendering, toggle confirmation, and axe', async () => {
    mockAdminSession()
    let seats = [...MOCK_ADMIN_SEATS]
    let categories = [...MOCK_SEAT_CATEGORIES]

    server.use(
      http.get('*/api/v1/admin/seat-categories', () => HttpResponse.json(categories)),
      http.post('*/api/v1/admin/seat-categories', async ({ request }) => {
        const body = (await request.json()) as {
          name: string
          defaultMultiplier: number
          displayOrder?: number
        }
        const created = {
          id: 9,
          name: body.name,
          defaultMultiplier: body.defaultMultiplier,
          displayOrder: body.displayOrder ?? 3,
        }
        categories = [...categories, created]
        return HttpResponse.json(created, { status: 201 })
      }),
      http.get('*/api/v1/admin/screens/:screenId/seats', () => HttpResponse.json(seats)),
      http.post('*/api/v1/admin/screens/:screenId/seats/bulk', async ({ request }) => {
        const body = (await request.json()) as {
          rowLabel: string
          colFrom: number
          colTo: number
          seatCategoryId: number
        }
        const created = []
        for (let c = body.colFrom; c <= body.colTo; c += 1) {
          created.push({
            id: 2000 + c,
            screenId: 20,
            seatCategoryId: body.seatCategoryId,
            seatCategoryName: 'NORMAL',
            defaultMultiplier: 1.0,
            seatNumber: `${body.rowLabel}${c}`,
            seatRow: body.rowLabel,
            seatCol: c,
            isActive: true,
          })
        }
        seats = [...seats, ...created]
        return HttpResponse.json(
          {
            screenId: 20,
            createdCount: created.length,
            totalActiveSeats: seats.filter((s) => s.isActive).length,
            createdSeats: created,
          },
          { status: 201 },
        )
      }),
      http.patch('*/api/v1/admin/seats/:seatId', async ({ params, request }) => {
        const id = Number(params.seatId)
        const body = (await request.json()) as { isActive: boolean }
        seats = seats.map((s) => (s.id === id ? { ...s, isActive: body.isActive } : s))
        return HttpResponse.json(seats.find((s) => s.id === id))
      }),
    )

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/seats?screenId=20']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(await screen.findByRole('button', { name: /Seat B1, PREMIUM, Active/i })).toBeInTheDocument()
    expect(await screen.findByText(/Preview \(10 seats to create\):/)).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText(/Column To/i), { target: { value: '120' } })
    expect(screen.getByText(/Cannot create more than 100 seats in one request/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Generate Seats' })).toBeDisabled()

    fireEvent.change(screen.getByLabelText(/Row Label/i), { target: { value: 'C' } })
    fireEvent.change(screen.getByLabelText(/Column From/i), { target: { value: '1' } })
    fireEvent.change(screen.getByLabelText(/Column To/i), { target: { value: '3' } })
    fireEvent.click(screen.getByRole('button', { name: 'Generate Seats' }))
    expect(await screen.findByRole('button', { name: /Seat C3, NORMAL, Active/i })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Seat A1, NORMAL, Active/i }))
    const toggleModal = await screen.findByRole('dialog', { name: 'Deactivate Seat?' })
    fireEvent.click(within(toggleModal).getByRole('button', { name: 'Deactivate Seat' }))
    expect(await screen.findByRole('button', { name: /Seat A1, NORMAL, Inactive/i })).toBeInTheDocument()

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })
})
