import axe from 'axe-core'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { savePersistedCity } from '../lib/storage'
import { AppRouter } from '../routes/AppRouter'
import { MOCK_MOVIES } from './fixtures'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

function LocationSpy() {
  const loc = useLocation()
  return (
    <span data-testid="loc-spy">
      {loc.pathname}
      {loc.search}
    </span>
  )
}

function renderDiscoveryRoute(route: string) {
  return render(
    <MemoryRouter initialEntries={[route]}>
      <AppProviders skipBootRefresh>
        <LocationSpy />
        <AppRouter />
      </AppProviders>
    </MemoryRouter>,
  )
}

describe('Discovery screens (4.1 Home, 4.2 CityModal, 4.6 Catalog, 4.7 GlobalSearch, 4.8 Filters)', () => {
  it('opens non-dismissible CitySelectorModal on first visit to /, searches cities, persists selection, and loads Home rails', async () => {
    const cityQueries: string[] = []
    server.use(
      http.get('*/api/v1/cities', ({ request }) => {
        const search = new URL(request.url).searchParams.get('search') ?? ''
        cityQueries.push(search)
        return HttpResponse.json([
          { id: 1, name: 'Mumbai', state: 'Maharashtra', isPopular: true },
          { id: 3, name: 'Aurangabad', state: 'Maharashtra', isPopular: false },
          { id: 4, name: 'Aurangabad', state: 'Bihar', isPopular: false },
        ])
      }),
    )

    renderDiscoveryRoute('/')
    expect(await screen.findByRole('dialog')).toBeInTheDocument()
    // Non-dismissible until city chosen (no Close modal button)
    expect(screen.queryByRole('button', { name: 'Close modal' })).not.toBeInTheDocument()

    // Disambiguated "City, State"
    expect(await screen.findAllByText('Aurangabad')).toHaveLength(2)
    expect(screen.getAllByText(', Maharashtra')).toHaveLength(2)
    expect(screen.getByText(', Bihar')).toBeInTheDocument()

    // Debounced city search (wait for initial render first, then search)
    const searchInput = await screen.findByLabelText('Search for your city')
    fireEvent.change(searchInput, {
      target: { value: 'Mum' },
    })
    await waitFor(
      () => {
        expect(cityQueries).toContain('Mum')
      },
      { timeout: 3000 },
    )

    // Select Mumbai -> persists & loads Home (scope to All Cities list so Popular Cities button never races)
    const allCitiesRegion = await screen.findByRole('region', { name: 'All Cities' })
    fireEvent.click(
      await within(allCitiesRegion).findByRole('button', { name: /Mumbai,\s*Maharashtra/i }),
    )
    await waitFor(
      () => {
        expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
      },
      { timeout: 3000 },
    )
    expect(
      await screen.findByRole('heading', { name: 'Now Showing in Mumbai' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Echoes of Horizon/i })).toHaveAttribute(
      'href',
      '/movies/101',
    )
    expect(JSON.parse(localStorage.getItem('cinepulse_selected_city') || '{}').name).toBe(
      'Mumbai',
    )
  })

  it('shows Home empty and error+retry states accurately', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })

    let attempt = 0
    server.use(
      http.get('*/api/v1/movies/filter', ({ request }) => {
        attempt += 1
        const status = new URL(request.url).searchParams.get('status')
        if (attempt <= 2) {
          return HttpResponse.json(
            { status: 500, code: 'INTERNAL_ERROR', title: 'Error', detail: 'DB glitch' },
            { status: 500 },
          )
        }
        return HttpResponse.json({
          content: status === 'COMING_SOON' ? [MOCK_MOVIES[1]] : [],
          page: 0,
          size: 8,
          totalElements: status === 'COMING_SOON' ? 1 : 0,
          totalPages: status === 'COMING_SOON' ? 1 : 0,
          last: true,
        })
      }),
    )

    renderDiscoveryRoute('/')
    expect(
      await screen.findByRole('heading', { name: 'Unable to load movies right now' }),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Try Again' }))
    expect(
      await screen.findByText('No movies currently scheduled in Mumbai'),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Change City' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View Coming Soon' })).toBeInTheDocument()
  })

  it('supports GlobalSearch keyboard navigation and Enter routing to /movies?title=', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })
    setDesktopViewport(true)

    renderDiscoveryRoute('/')
    await screen.findByRole('heading', { name: 'Now Showing in Mumbai' })

    fireEvent.click(screen.getByRole('button', { name: 'Search movies and cinemas' }))
    const searchDialog = await screen.findByRole('dialog')
    expect(searchDialog).toBeInTheDocument()

    const box = within(searchDialog).getByLabelText('Search movies and cinemas')
    fireEvent.change(box, { target: { value: 'Echo' } })

    expect(
      await screen.findByRole('option', { name: /Echoes of Horizon/i }),
    ).toBeInTheDocument()

    fireEvent.keyDown(box, { key: 'ArrowDown' })
    fireEvent.keyDown(box, { key: 'Enter' })

    await waitFor(() => {
      expect(screen.getByTestId('loc-spy')).toHaveTextContent('/movies/101')
    })

    // Open search again and press Enter directly without option selected -> /movies?title=Horizon
    fireEvent.click(screen.getByRole('button', { name: 'Search movies and cinemas' }))
    const searchDialog2 = await screen.findByRole('dialog')
    const box2 = within(searchDialog2).getByLabelText('Search movies and cinemas')
    fireEvent.change(box2, { target: { value: 'Horizon' } })
    fireEvent.keyDown(box2, { key: 'Enter' })
    await waitFor(() => {
      expect(screen.getByTestId('loc-spy')).toHaveTextContent('/movies?title=Horizon')
    })
  })

  it('synchronizes Catalog filters & sort with URL on desktop (1280px) and mobile drawer (390px) and passes axe', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })
    const filterCalls: URLSearchParams[] = []

    server.use(
      http.get('*/api/v1/movies/filter', ({ request }) => {
        const sp = new URL(request.url).searchParams
        filterCalls.push(sp)
        return HttpResponse.json({
          content: [
            {
              ...MOCK_MOVIES[0],
              derivedStatus: 'NO_UPCOMING_SHOWS',
            },
          ],
          page: 0,
          size: 12,
          totalElements: 1,
          totalPages: 1,
          last: true,
        })
      }),
    )

    // Desktop with FilterSidebar
    setDesktopViewport(true)
    const desktop = renderDiscoveryRoute('/movies')
    expect(await screen.findByText('No upcoming shows in Mumbai')).toBeInTheDocument()
    expect(screen.getByRole('complementary', { name: 'Movie filters' })).toBeInTheDocument()

    fireEvent.click(await screen.findByRole('button', { name: 'Hindi' }))
    await waitFor(() => {
      expect(screen.getByTestId('loc-spy')).toHaveTextContent('languageId=2')
    })

    fireEvent.change(screen.getByLabelText('Sort movies'), {
      target: { value: 'RATING_DESC' },
    })
    await waitFor(() => {
      expect(screen.getByTestId('loc-spy')).toHaveTextContent('sort=RATING_DESC')
    })

    await act(async () => {
      const results = await axe.run(desktop.container)
      expect(
        results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious'),
      ).toEqual([])
    })
    desktop.unmount()

    // Mobile with MobileFilterDrawer
    setDesktopViewport(false)
    const mobile = renderDiscoveryRoute('/movies')
    expect(await screen.findByRole('button', { name: /Filters/i })).toBeInTheDocument()
    expect(screen.queryByRole('complementary', { name: 'Movie filters' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Filters/i }))
    expect(await screen.findByRole('dialog', { name: 'Filter Movies' })).toBeInTheDocument()
    fireEvent.click(await screen.findByRole('button', { name: 'IMAX' }))
    fireEvent.click(screen.getByRole('button', { name: 'Apply Filters' }))

    await waitFor(() => {
      expect(screen.getByTestId('loc-spy')).toHaveTextContent('formatId=2')
    })
    expect(filterCalls.some((sp) => sp.get('formatId') === '2')).toBe(true)
    mobile.unmount()
  })
})
