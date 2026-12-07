import { useState } from 'react'
import { act, fireEvent, render, renderHook, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Button, FormField, Input, Modal, Pagination } from '../components/ui'
import { useAsync } from '../hooks/useAsync'
import { useServerCountdown } from '../hooks/useServerCountdown'
import { formatDuration, formatSeatList } from '../lib/format'
import { formatInr } from '../lib/money'

function ModalHost() {
  const [open, setOpen] = useState(false)
  return (
    <div>
      <button type="button" onClick={() => setOpen(true)}>
        Launch Modal
      </button>
      <Modal open={open} onClose={() => setOpen(false)} title="Confirm Selection">
        <button type="button">First Control</button>
        <button type="button" onClick={() => setOpen(false)}>
          Second Control
        </button>
      </Modal>
    </div>
  )
}

describe('Hooks, formatting utilities & UI kit', () => {
  afterEach(() => {
    vi.useRealTimers()
  })

  it('computes clock-drift-safe countdown from holdExpiresAt - serverTime and expires cleanly', () => {
    vi.useFakeTimers()
    // Simulate skewed client wall clock (+2 hours ahead of serverTime)
    vi.setSystemTime(new Date('2026-12-07T12:00:00Z'))

    const serverTime = '2026-12-07T10:00:00Z'
    const holdExpiresAt = '2026-12-07T10:00:05Z'

    const { result } = renderHook(() => useServerCountdown(holdExpiresAt, serverTime))
    expect(result.current.remainingSeconds).toBe(5)
    expect(result.current.expired).toBe(false)

    act(() => {
      vi.advanceTimersByTime(3000)
    })
    expect(result.current.remainingSeconds).toBe(2)
    expect(result.current.expired).toBe(false)

    act(() => {
      vi.advanceTimersByTime(2000)
    })
    expect(result.current.remainingSeconds).toBe(0)
    expect(result.current.expired).toBe(true)
  })

  it('aborts in-flight useAsync fetch on unmount', async () => {
    let aborted = false
    const fetcher = vi.fn(
      (signal: AbortSignal) =>
        new Promise<string>(() => {
          signal.addEventListener('abort', () => {
            aborted = true
          })
        }),
    )

    const { unmount } = renderHook(() => useAsync(fetcher, []))
    await act(async () => {
      await Promise.resolve()
    })
    expect(fetcher).toHaveBeenCalledTimes(1)
    unmount()
    expect(aborted).toBe(true)
  })

  it('blocks double clicks on Button when loading or disabled', () => {
    const onClick = vi.fn()
    const { rerender } = render(
      <Button loading onClick={onClick}>
        Pay Now
      </Button>,
    )

    const btn = screen.getByRole('button', { name: 'Pay Now' })
    expect(btn).toBeDisabled()
    expect(btn).toHaveAttribute('aria-busy', 'true')
    fireEvent.click(btn)
    expect(onClick).not.toHaveBeenCalled()

    rerender(
      <Button disabled onClick={onClick}>
        Pay Now
      </Button>,
    )
    fireEvent.click(btn)
    expect(onClick).not.toHaveBeenCalled()

    rerender(<Button onClick={onClick}>Pay Now</Button>)
    fireEvent.click(btn)
    expect(onClick).toHaveBeenCalledTimes(1)
  })

  it('wires FormField label, hint, error, aria-describedby, and aria-invalid onto Input', () => {
    render(
      <FormField
        label="Email Address"
        htmlFor="email-input"
        hint="Use your registered email"
        error="Invalid email format"
        required
      >
        <Input id="email-input" />
      </FormField>,
    )

    const input = screen.getByLabelText(/Email Address/i)
    expect(input).toHaveAttribute('aria-invalid', 'true')
    expect(input).toHaveAttribute('aria-describedby', 'email-input-hint email-input-error')
    expect(screen.getByRole('alert')).toHaveTextContent('Invalid email format')
  })

  it('traps focus in Modal, locks scroll, closes on Escape, and restores focus', () => {
    render(<ModalHost />)
    const trigger = screen.getByRole('button', { name: 'Launch Modal' })
    trigger.focus()
    fireEvent.click(trigger)

    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(document.body.style.overflow).toBe('hidden')

    const closeBtn = screen.getByRole('button', { name: 'Close modal' })
    const secondBtn = screen.getByRole('button', { name: 'Second Control' })

    // Initial focus goes to first focusable control in dialog (Close button)
    expect(closeBtn).toHaveFocus()

    // Shift+Tab from first element wraps to last focusable element
    fireEvent.keyDown(document, { key: 'Tab', shiftKey: true })
    expect(secondBtn).toHaveFocus()

    // Tab from last element wraps back to first focusable element
    fireEvent.keyDown(document, { key: 'Tab' })
    expect(closeBtn).toHaveFocus()

    // Escape closes modal, unlocks scroll, and returns focus to trigger
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(document.body.style.overflow).toBe('')
    expect(trigger).toHaveFocus()
  })

  it('renders Pagination with aria-current and disabled edge buttons', () => {
    const onPageChange = vi.fn()
    render(
      <Pagination
        page={0}
        totalPages={3}
        totalElements={30}
        onPageChange={onPageChange}
      />,
    )

    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Page 1' })).toHaveAttribute('aria-current', 'page')

    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(onPageChange).toHaveBeenCalledWith(1)
  })

  it('formats INR money, movie durations, and seat lists cleanly', () => {
    expect(formatInr(275.5)).toContain('275.50')
    expect(formatInr(275.5)).toContain('₹')
    expect(formatDuration(142)).toBe('2h 22m')
    expect(formatDuration(45)).toBe('45m')
    expect(formatSeatList(['A1', 'A2', 'B5'])).toBe('A1, A2, B5')
  })
})
