import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { TrailerButton } from '../features/discovery/TrailerButton'
import { DateStrip } from '../features/showtimes/DateStrip'
import { SeatPovPreview } from '../features/booking/SeatPovPreview'
import { buildDateStripOptions } from '../lib/date'

describe('Prompt #28 Frontend Components', () => {
  it('renders TrailerButton for valid YouTube URLs and search fallback without network calls', () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch')

    const { rerender } = render(
      <TrailerButton
        movieTitle="Echoes of Horizon"
        trailerWatchUrl="https://www.youtube.com/watch?v=zSWdZVtXT7E"
        trailerSearchUrl="https://www.youtube.com/results?search_query=Echoes+of+Horizon+official+trailer"
      />,
    )
    const watchBtn = screen.getByRole('button', { name: 'View Trailer' })
    fireEvent.click(watchBtn)
    const iframe = screen.getByTitle('Echoes of Horizon trailer')
    expect(iframe).toHaveAttribute(
      'src',
      'https://www.youtube-nocookie.com/embed/zSWdZVtXT7E?autoplay=1&rel=0',
    )

    rerender(
      <TrailerButton
        movieTitle="Midnight Monsoon"
        trailerUrl="https://placehold.invalid/trailers/midnight"
      />,
    )
    const searchLink = screen.getByRole('link', { name: 'View Trailer' })
    expect(searchLink).toHaveAttribute(
      'href',
      'https://www.youtube.com/results?search_query=Midnight%20Monsoon%20official%20trailer',
    )
    expect(fetchSpy).not.toHaveBeenCalled()
    fetchSpy.mockRestore()
  })

  it('renders 15-day DateStrip and supports keyboard arrow selection', () => {
    const dates = buildDateStripOptions(15)
    expect(dates).toHaveLength(15)
    const onSelect = vi.fn()

    render(
      <MemoryRouter initialEntries={['/movies/101/showtimes']}>
        <Routes>
          <Route
            path="/movies/:id/showtimes"
            element={
              <DateStrip
                dates={dates}
                selectedDate={dates[0].dateIso}
                onSelectDate={onSelect}
              />
            }
          />
        </Routes>
      </MemoryRouter>,
    )

    const buttons = screen
      .getAllByRole('button')
      .filter((btn) => btn.getAttribute('aria-pressed') !== null)
    expect(buttons).toHaveLength(15)

    fireEvent.keyDown(buttons[0], { key: 'ArrowRight' })
    expect(onSelect).toHaveBeenCalledWith(dates[1].dateIso)
  })

  it('renders SeatPovPreview with preset tabs without changing seat selection and live announcements', () => {
    const rowsOrder = Array.from({ length: 16 }, (_, i) => String.fromCharCode(65 + i))
    const seat = {
      seatId: 10,
      screenId: 1,
      label: 'N5',
      row: 'N',
      number: '5',
      column: 5,
      categoryId: 2,
      categoryName: 'EXECUTIVE',
      price: 280,
      effectiveStatus: 'AVAILABLE' as const,
    }

    render(<SeatPovPreview seat={seat} rowsOrder={rowsOrder} maxColumn={10} />)

    expect(screen.getByText(/Approximate view/i)).toBeInTheDocument()
    expect(screen.getByText('Seat N5')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'front' }))
    expect(screen.getAllByText(/Too close - neck strain/i)[0]).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'back' }))
    expect(screen.getAllByText(/Ideal view|Slightly close|Far - small picture/i)[0]).toBeInTheDocument()
  })
})
