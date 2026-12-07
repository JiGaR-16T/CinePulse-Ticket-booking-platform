import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import App from '../app/App'
import { savePersistedCity } from '../lib/storage'

describe('App', () => {
  it('renders CinePulse shell and Home discovery content on root route', async () => {
    savePersistedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })
    window.history.pushState({}, '', '/')
    render(<App />)
    expect(await screen.findByText('CinePulse')).toBeInTheDocument()
    expect(
      await screen.findByRole('heading', { name: 'Now Showing in Mumbai' }),
    ).toBeInTheDocument()
  })
})
