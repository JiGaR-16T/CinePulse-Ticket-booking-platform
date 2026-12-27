import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { LaunchSplash } from '../components/common/LaunchSplash'

describe('LaunchSplash native SVG animation', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    window.sessionStorage.clear()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('renders native responsive SVG ticket + ring + heartbeat pulse without any video element and transitions smoothly', () => {
    const { container } = render(<LaunchSplash forcePlay />)

    const overlay = screen.getByTestId('launch-splash')
    expect(overlay.className).toContain('fixed inset-0')
    expect(overlay.className).not.toContain('cp-exiting')
    expect(container.querySelector('video')).toBeNull()

    const svg = container.querySelector('svg')
    expect(svg).not.toBeNull()
    expect(svg?.getAttribute('viewBox')).toBe('0 0 360 360')
    expect(svg?.querySelector('circle.cp-ring-stroke')).not.toBeNull()
    expect(svg?.querySelector('path.cp-ticket-outline')).not.toBeNull()
    expect(svg?.querySelector('path.cp-pulse-path')).not.toBeNull()

    act(() => {
      vi.advanceTimersByTime(3250)
    })
    expect(screen.getByTestId('launch-splash').className).toContain('cp-exiting')

    act(() => {
      vi.advanceTimersByTime(450)
    })
    expect(screen.queryByTestId('launch-splash')).toBeNull()
    expect(window.sessionStorage.getItem('cinepulse.splash.seen.v5')).toBe('1')
  })

  it('allows skipping immediately with SKIP INTRO', () => {
    render(<LaunchSplash forcePlay />)

    fireEvent.click(screen.getByRole('button', { name: 'SKIP INTRO' }))
    expect(screen.getByTestId('launch-splash').className).toContain('cp-exiting')

    act(() => {
      vi.advanceTimersByTime(450)
    })
    expect(screen.queryByTestId('launch-splash')).toBeNull()
  })
})
