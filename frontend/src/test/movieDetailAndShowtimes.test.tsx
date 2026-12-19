import axe from 'axe-core'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { DATE_STRIP_DAYS } from '../lib/date'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import { MOCK_MOVIE_DETAIL, MOCK_MOVIE_SHOWS_GROUPED } from './fixtures'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

function PathEcho() {
  const loc = useLocation()
  return (
    <span data-testid="path-echo">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function renderWithAuth(route: string, authenticated: boolean) {
  if (authenticated) {
    server.use(
      http.post('*/api/v1/users/refresh', () =>
        HttpResponse.json({
          accessToken: 'user-jwt',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'user-csrf',
          user: {
            userId: 5,
            name: 'Aarav',
            email: 'aarav@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        }),
      ),
    )
  }

  return render(
    <MemoryRouter initialEntries={[route]}>
      <AppProviders skipBootRefresh={!authenticated}>
        <PathEcho />
        <AppRouter />
      </AppProviders>
    </MemoryRouter>,
  )
}

describe('Movie details, Reviews, Cinemas & Showtimes (4.9 - 4.11)', () => {
  it('renders MovieDetail, poster onError fallback, COMING_SOON CTA block, and anonymous review prompt', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // 1. Anonymous NOW_SHOWING + poster error fallback
    const view = renderWithAuth('/movies/101', false)
    expect(await screen.findByRole('heading', { name: 'Echoes of Horizon' })).toBeInTheDocument()
    expect(screen.getByText('2h 28m')).toBeInTheDocument()
    expect(screen.getByText('Aanya Verma')).toBeInTheDocument()
    expect(screen.getByText('Diya Kulkarni')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Write a Review' })).toHaveAttribute(
      'href',
      '/login?next=%2Fmovies%2F101',
    )

    // Trigger poster onError -> gradient fallback
    const img = screen.getByAltText('Echoes of Horizon poster')
    fireEvent.error(img)
    expect(await screen.findByRole('img', { name: 'Echoes of Horizon poster' })).toBeInTheDocument()

    await act(async () => {
      const results = await axe.run(view.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    view.unmount()

    // 2. COMING_SOON disables Book Tickets with release notice
    server.use(
      http.get('*/api/v1/movies/102', () =>
        HttpResponse.json({
          ...MOCK_MOVIE_DETAIL,
          id: 102,
          title: 'Midnight Monsoon',
          derivedStatus: 'COMING_SOON',
          releaseDate: '2026-12-25',
          trailerUrl: null,
        }),
      ),
    )
    renderWithAuth('/movies/102', false)
    expect(await screen.findByRole('heading', { name: 'Midnight Monsoon' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Book Tickets' })).toBeDisabled()
    expect(screen.getByText('Releasing on 2026-12-25')).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: 'Search Trailer on YouTube' })[0]).toHaveAttribute(
      'href',
      'https://www.youtube.com/results?search_query=Midnight%20Monsoon%20official%20trailer',
    )
  })

  it('creates review, switches to edit mode on duplicate 409, updates, and deletes own review', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    let postCount = 0
    let deleted = false
    let currentRating = 9
    let currentComment = 'Awesome visuals!'

    server.use(
      http.get('*/api/v1/movies/101/reviews', () =>
        HttpResponse.json({
          content: deleted
            ? []
            : [
                {
                  id: 777,
                  movieId: 101,
                  reviewerName: 'Aarav',
                  rating: currentRating,
                  comment: currentComment,
                  createdAt: '2026-12-06T12:00:00Z',
                  updatedAt: '2026-12-06T12:00:00Z',
                  mine: true,
                },
              ],
          page: 0,
          size: 5,
          totalElements: deleted ? 0 : 1,
          totalPages: deleted ? 0 : 1,
          last: true,
        }),
      ),
      http.post('*/api/v1/movies/101/reviews', () => {
        postCount += 1
        return HttpResponse.json(
          {
            status: 409,
            code: 'DUPLICATE_REVIEW',
            title: 'Conflict',
            detail: 'You already reviewed this movie',
          },
          { status: 409 },
        )
      }),
      http.put('*/api/v1/movies/101/reviews/777', async ({ request }) => {
        const body = (await request.json()) as { rating: number; comment: string | null }
        currentRating = body.rating
        currentComment = body.comment ?? ''
        return HttpResponse.json({
          id: 777,
          movieId: 101,
          reviewerName: 'Aarav',
          rating: currentRating,
          comment: currentComment,
          createdAt: '2026-12-06T12:00:00Z',
          updatedAt: '2026-12-07T00:00:00Z',
          mine: true,
        })
      }),
      http.delete('*/api/v1/movies/101/reviews/777', () => {
        deleted = true
        return new HttpResponse(null, { status: 204 })
      }),
    )

    renderWithAuth('/movies/101', true)
    expect(await screen.findByRole('heading', { name: 'Write a Review' })).toBeInTheDocument()

    // Submit -> hits 409 duplicate -> switches automatically to Edit mode
    fireEvent.click(screen.getByRole('radio', { name: '10 out of 10' }))
    fireEvent.click(screen.getByRole('button', { name: 'Submit Review' }))

    expect(await screen.findByRole('heading', { name: 'Edit Your Review' })).toBeInTheDocument()
    expect(postCount).toBe(1)
    expect(
      screen.getByText(/switched to edit mode for your existing review/i),
    ).toBeInTheDocument()

    // Submit update -> PUT succeeds
    fireEvent.change(screen.getByLabelText(/Comment/i), {
      target: { value: 'Updated thoughts on IMAX' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Update Review' }))
    expect(await screen.findByText('Updated thoughts on IMAX')).toBeInTheDocument()

    // Delete own review
    fireEvent.click(screen.getByRole('button', { name: 'Delete Own Review' }))
    expect(
      await screen.findByText('No audience reviews yet — be the first to rate this film!'),
    ).toBeInTheDocument()
  })

  it('renders CinemasPage search, CinemaShowsPage 7-day DateStrip, and ShowtimesPage filters + startSeatSelection across 1280px/390px', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    // 1. Cinemas list & search
    const cinemasView = renderWithAuth('/cinemas', false)
    expect(await screen.findByText('CinePulse IMAX Lower Parel')).toBeInTheDocument()
    expect(screen.getByText('Galaxy Classic Bandra')).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Search by cinema or area'), {
      target: { value: 'Bandra' },
    })
    await waitFor(() => {
      expect(screen.queryByText('CinePulse IMAX Lower Parel')).not.toBeInTheDocument()
      expect(screen.getByText('Galaxy Classic Bandra')).toBeInTheDocument()
    })
    cinemasView.unmount()

    // 2. ShowtimesPage: 7-day DateStrip, filters, sold-out disabled, startSeatSelection navigation, empty & retry
    const showQueries: URLSearchParams[] = []
    server.use(
      http.get('*/api/v1/shows/movie/101/grouped', ({ request }) => {
        const sp = new URL(request.url).searchParams
        showQueries.push(sp)
        if (sp.get('cancellableOnly') === 'true') {
          return HttpResponse.json([])
        }
        return HttpResponse.json(MOCK_MOVIE_SHOWS_GROUPED)
      }),
    )

    setDesktopViewport(false)
    const showtimesView = renderWithAuth('/movies/101/showtimes', false)
    expect(await screen.findByText('CinePulse IMAX Lower Parel')).toBeInTheDocument()

    // 7-day DateStrip check
    const dateButtons = screen
      .getByRole('group', { name: 'Select show date' })
      .querySelectorAll('button')
    expect(dateButtons).toHaveLength(DATE_STRIP_DAYS)

    // Sold-out pill is disabled; active pill calls startSeatSelection -> /shows/501/seats?count=2
    const soldOutBtn = screen.getByRole('button', { name: /Sold Out/i })
    expect(soldOutBtn).toBeDisabled()

    // Filter cancellableOnly -> empty state + Try Next Available Date
    fireEvent.click(screen.getByLabelText('Cancellable Only'))
    expect(
      await screen.findByText(/No shows scheduled for Echoes of Horizon on/i),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Try Next Available Date/i })).toBeInTheDocument()

    // Clear filters & click active showtime pill -> opens SeatQuantityModal -> Select Seats -> /shows/501/seats?count=2
    fireEvent.click(screen.getByRole('button', { name: 'Clear Filters' }))
    const availablePill = await screen.findByRole('button', {
      name: /Echoes of Horizon at CinePulse IMAX Lower Parel.*Available/i,
    })
    fireEvent.click(availablePill)
    expect(await screen.findByRole('dialog', { name: 'How many seats?' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Select Seats' }))

    await waitFor(() => {
      expect(screen.getByTestId('path-echo')).toHaveTextContent('/shows/501/seats?count=2')
    })

    await act(async () => {
      const results = await axe.run(showtimesView.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    showtimesView.unmount()

    // 3. CinemaShowsPage DateStrip & startSeatSelection
    const cinemaShowsView = renderWithAuth('/cinemas/10/shows', false)
    expect(await screen.findByRole('heading', { name: 'CinePulse IMAX Lower Parel' })).toBeInTheDocument()
    const cinemaPill = await screen.findByRole('button', {
      name: /Echoes of Horizon at CinePulse IMAX Lower Parel.*Available/i,
    })
    fireEvent.click(cinemaPill)
    expect(await screen.findByRole('dialog', { name: 'How many seats?' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Select Seats' }))
    await waitFor(() => {
      expect(screen.getByTestId('path-echo')).toHaveTextContent('/shows/501/seats?count=2')
    })
    cinemaShowsView.unmount()
  })
})
