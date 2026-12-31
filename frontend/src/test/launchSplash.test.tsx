import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { LaunchSplash } from '../components/common/LaunchSplash'

describe('LaunchSplash video splash', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    window.sessionStorage.clear()
    vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue(undefined)
    delete window.AndroidSplash
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
    delete window.AndroidSplash
  })

  it('keeps video hidden at opacity-0 until playing fires, notifies native splash, and transitions smoothly on end', () => {
    const markReady = vi.fn()
    window.AndroidSplash = { markReady }

    const { container } = render(<LaunchSplash forcePlay />)

    const overlay = screen.getByTestId('launch-splash')
    expect(overlay.className).toContain('fixed inset-0')
    expect(overlay.className).toContain('opacity-100')

    const video = container.querySelector('video')
    expect(video).not.toBeNull()
    expect(video?.getAttribute('src')).toBe('/cinepulse-splash.mp4')
    expect(video?.muted).toBe(true)
    expect(video?.autoplay).toBe(true)
    expect(video?.playsInline).toBe(true)
    expect(video?.controls).toBe(false)
    expect(video?.className).toContain('object-contain')
    expect(video?.className).toContain('opacity-0')
    expect(video?.className).toContain('max-h-[70dvh]')
    expect(video?.className).toContain('max-w-[420px]')
    expect(video?.className).toContain('lg:max-w-[840px]')
    expect(markReady).not.toHaveBeenCalled()

    fireEvent.playing(video!)
    expect(video?.className).toContain('opacity-100')
    expect(markReady).toHaveBeenCalledTimes(1)

    fireEvent.ended(video!)
    expect(overlay.className).toContain('opacity-0')

    act(() => {
      vi.advanceTimersByTime(400)
    })
    expect(screen.queryByTestId('launch-splash')).toBeNull()
    expect(window.sessionStorage.getItem('cinepulse.splash.seen.v3')).toBe('1')
  })

  it('skips to home and releases native splash after 3s if video never starts playing', () => {
    const markReady = vi.fn()
    window.AndroidSplash = { markReady }

    render(<LaunchSplash forcePlay />)
    expect(screen.getByTestId('launch-splash').className).toContain('opacity-100')

    act(() => {
      vi.advanceTimersByTime(3000)
    })
    expect(markReady).toHaveBeenCalled()
    expect(screen.getByTestId('launch-splash').className).toContain('opacity-0')

    act(() => {
      vi.advanceTimersByTime(400)
    })
    expect(screen.queryByTestId('launch-splash')).toBeNull()
  })

  it('allows skipping immediately with SKIP INTRO', () => {
    render(<LaunchSplash forcePlay />)

    const skipBtn = screen.getByRole('button', { name: 'SKIP INTRO' })
    fireEvent.click(skipBtn)
    expect(screen.getByTestId('launch-splash').className).toContain('opacity-0')

    act(() => {
      vi.advanceTimersByTime(400)
    })
    expect(screen.queryByTestId('launch-splash')).toBeNull()
  })
})
