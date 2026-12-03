import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import App from '../app/App'

describe('App', () => {
  it('renders CinePulse on root route', () => {
    render(<App />)
    expect(screen.getByText('CinePulse')).toBeInTheDocument()
  })
})
