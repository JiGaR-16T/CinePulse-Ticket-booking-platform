import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import axe from 'axe-core'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { QrCameraScanner } from '../features/admin'
import { AppRouter } from '../routes/AppRouter'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

vi.mock('jsqr', () => ({
  default: vi.fn(),
}))

import jsQR from 'jsqr'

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

function createFakeMediaStream() {
  const stop = vi.fn()
  const track = { stop } as unknown as MediaStreamTrack
  const stream = {
    getTracks: () => [track],
  } as unknown as MediaStream
  return { stream, stop }
}

describe('Admin Ticket Scanner & Desk Verify (5.14) and QrCameraScanner', () => {
  const originalBarcodeDetector = (window as unknown as { BarcodeDetector?: unknown }).BarcodeDetector
  const originalMediaDevices = navigator.mediaDevices
  const originalGetContext = HTMLCanvasElement.prototype.getContext

  afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
    vi.mocked(jsQR).mockReset()
    ;(window as unknown as { BarcodeDetector?: unknown }).BarcodeDetector =
      originalBarcodeDetector
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: originalMediaDevices,
    })
    HTMLCanvasElement.prototype.getContext = originalGetContext
  })

  it('shows permission denied guidance without throwing', async () => {
    const onError = vi.fn()
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: {
        getUserMedia: vi
          .fn()
          .mockRejectedValue(Object.assign(new Error('Denied'), { name: 'NotAllowedError' })),
      },
    })

    render(<QrCameraScanner enabled onResult={vi.fn()} onError={onError} />)

    expect(
      await screen.findByText(/Camera permission was denied/i),
    ).toBeInTheDocument()
    expect(onError).toHaveBeenCalledWith(expect.stringMatching(/Camera permission was denied/i))
  })

  it('shows unavailable device guidance when no camera exists', async () => {
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: {
        getUserMedia: vi
          .fn()
          .mockRejectedValue(Object.assign(new Error('None'), { name: 'NotFoundError' })),
      },
    })

    render(<QrCameraScanner enabled onResult={vi.fn()} />)

    expect(
      await screen.findByText(/No accessible camera device detected/i),
    ).toBeInTheDocument()
  })

  it('decodes frames with BarcodeDetector, enforces scan cooldown, and stops tracks on stop and unmount', async () => {
    vi.useFakeTimers()
    const { stream, stop } = createFakeMediaStream()
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: { getUserMedia: vi.fn().mockResolvedValue(stream) },
    })

    const detect = vi.fn().mockResolvedValue([{ rawValue: 'SIGNED_QR_SECRET_TOKEN_99' }])
    class MockBarcodeDetector {
      detect = detect
    }
    ;(window as unknown as { BarcodeDetector?: unknown }).BarcodeDetector =
      MockBarcodeDetector

    vi.spyOn(HTMLVideoElement.prototype, 'play').mockResolvedValue(undefined)
    Object.defineProperty(HTMLVideoElement.prototype, 'readyState', {
      configurable: true,
      get: () => 4,
    })
    Object.defineProperty(HTMLVideoElement.prototype, 'videoWidth', {
      configurable: true,
      get: () => 320,
    })
    Object.defineProperty(HTMLVideoElement.prototype, 'videoHeight', {
      configurable: true,
      get: () => 240,
    })

    const onResult = vi.fn()
    const { rerender, unmount } = render(
      <QrCameraScanner enabled onResult={onResult} cooldownMs={3000} />,
    )

    await act(async () => {
      await Promise.resolve()
      await Promise.resolve()
    })

    await act(async () => {
      vi.advanceTimersByTime(360)
      await Promise.resolve()
    })
    expect(onResult).toHaveBeenCalledTimes(1)
    expect(onResult).toHaveBeenCalledWith('SIGNED_QR_SECRET_TOKEN_99')

    await act(async () => {
      vi.advanceTimersByTime(700)
      await Promise.resolve()
    })
    // Same payload inside 3000ms cooldown does not double-fire
    expect(onResult).toHaveBeenCalledTimes(1)

    await act(async () => {
      vi.advanceTimersByTime(3100)
      await Promise.resolve()
    })
    expect(onResult).toHaveBeenCalledTimes(2)

    rerender(<QrCameraScanner enabled={false} onResult={onResult} cooldownMs={3000} />)
    expect(stop).toHaveBeenCalledTimes(1)

    unmount()
  })

  it('falls back to jsQR when BarcodeDetector is unavailable and stops tracks on unmount', async () => {
    vi.useFakeTimers()
    const { stream, stop } = createFakeMediaStream()
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: { getUserMedia: vi.fn().mockResolvedValue(stream) },
    })
    delete (window as unknown as { BarcodeDetector?: unknown }).BarcodeDetector

    vi.spyOn(HTMLVideoElement.prototype, 'play').mockResolvedValue(undefined)
    Object.defineProperty(HTMLVideoElement.prototype, 'readyState', {
      configurable: true,
      get: () => 4,
    })
    Object.defineProperty(HTMLVideoElement.prototype, 'videoWidth', {
      configurable: true,
      get: () => 120,
    })
    Object.defineProperty(HTMLVideoElement.prototype, 'videoHeight', {
      configurable: true,
      get: () => 90,
    })
    HTMLCanvasElement.prototype.getContext = vi.fn(() => ({
      drawImage: vi.fn(),
      getImageData: vi.fn(() => ({
        data: new Uint8ClampedArray(120 * 90 * 4),
        width: 120,
        height: 90,
      })),
    })) as unknown as typeof HTMLCanvasElement.prototype.getContext

    vi.mocked(jsQR).mockReturnValue({
      data: 'JSQR_FALLBACK_PAYLOAD',
    } as ReturnType<typeof jsQR>)

    const onResult = vi.fn()
    const { unmount } = render(
      <QrCameraScanner enabled onResult={onResult} cooldownMs={3000} />,
    )

    await act(async () => {
      await Promise.resolve()
      await Promise.resolve()
    })
    await act(async () => {
      vi.advanceTimersByTime(360)
      await Promise.resolve()
    })

    expect(jsQR).toHaveBeenCalled()
    expect(onResult).toHaveBeenCalledWith('JSQR_FALLBACK_PAYLOAD')

    unmount()
    expect(stop).toHaveBeenCalledTimes(1)
  })

  it('validates manual QR states, never renders/persists qrPayload, and handles Manual Desk verification + axe', async () => {
    mockAdminSession()
    setDesktopViewport(true)

    const qrResponses = [
      () =>
        HttpResponse.json({
          valid: true,
          ticketCode: 'TKT-VALID-101',
          status: 'USED',
          seats: ['B1', 'B2'],
          movieTitle: 'Echoes of Horizon',
          scannedAt: '2026-12-07T12:30:00Z',
        }),
      () =>
        HttpResponse.json(
          { status: 400, code: 'INVALID_QR_PAYLOAD', title: 'Bad Request', detail: 'HMAC mismatch' },
          { status: 400 },
        ),
      () =>
        HttpResponse.json(
          {
            status: 400,
            code: 'PICKUP_TICKET_NOT_SCANNABLE',
            title: 'Bad Request',
            detail: 'Use desk verify',
          },
          { status: 400 },
        ),
      () =>
        HttpResponse.json(
          { status: 409, code: 'TICKET_VOIDED', title: 'Conflict', detail: 'Ticket cancelled/voided' },
          { status: 409 },
        ),
      () =>
        HttpResponse.json(
          { status: 409, code: 'TICKET_ALREADY_USED', title: 'Conflict', detail: 'Already scanned earlier' },
          { status: 409 },
        ),
    ]
    let qrIdx = 0

    server.use(
      http.post('*/api/v1/admin/tickets/validate', () => {
        const responder = qrResponses[Math.min(qrIdx++, qrResponses.length - 1)]
        return responder()
      }),
    )

    const { container } = render(
      <MemoryRouter initialEntries={['/admin/tickets/validate']}>
        <AppProviders>
          <AppRouter />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(
      await screen.findByRole('heading', { name: /Digital Ticket Scanner & Desk Verify/i }),
    ).toBeInTheDocument()

    const qrInput = screen.getByLabelText(/Manual Paste or USB Keyboard-Wedge Scanner/i)
    const rawSecretPayload = 'ULTRA_SECRET_HMAC_QR_DO_NOT_LEAK_XYZ'

    fireEvent.change(qrInput, { target: { value: rawSecretPayload } })
    fireEvent.click(screen.getByRole('button', { name: 'Validate QR' }))

    expect(await screen.findByText(/VALID ENTRY — M-Ticket Admitted/i)).toBeInTheDocument()
    expect(screen.getAllByText(/TKT-VALID-101/).length).toBeGreaterThanOrEqual(1)
    expect((qrInput as HTMLInputElement).value).toBe('')
    expect(screen.queryByText(new RegExp(rawSecretPayload))).not.toBeInTheDocument()
    expect(JSON.stringify(localStorage)).not.toContain(rawSecretPayload)
    expect(JSON.stringify(sessionStorage)).not.toContain(rawSecretPayload)

    // 400 INVALID_QR_PAYLOAD
    fireEvent.change(qrInput, { target: { value: 'BAD_PAYLOAD' } })
    fireEvent.submit(qrInput.closest('form')!)
    expect((await screen.findAllByText(/Invalid or Tampered QR Ticket/i)).length).toBeGreaterThanOrEqual(1)

    // 400 PICKUP_TICKET_NOT_SCANNABLE
    fireEvent.change(qrInput, { target: { value: 'PICKUP_PAYLOAD' } })
    fireEvent.click(screen.getByRole('button', { name: 'Validate QR' }))
    expect((await screen.findAllByText(/Box-Office Pickup Pass Rejected/i)).length).toBeGreaterThanOrEqual(1)

    // 409 TICKET_VOIDED
    fireEvent.change(qrInput, { target: { value: 'VOID_PAYLOAD' } })
    fireEvent.click(screen.getByRole('button', { name: 'Validate QR' }))
    expect((await screen.findAllByText(/Ticket Voided/i)).length).toBeGreaterThanOrEqual(1)

    // 409 TICKET_ALREADY_USED
    fireEvent.change(qrInput, { target: { value: 'DUP_PAYLOAD' } })
    fireEvent.click(screen.getByRole('button', { name: 'Validate QR' }))
    expect((await screen.findAllByText(/Duplicate Scan — Already Used/i)).length).toBeGreaterThanOrEqual(1)

    // Switch to Box Office / Manual Desk tab
    fireEvent.click(screen.getByRole('tab', { name: 'Box Office / Manual Desk' }))

    fireEvent.change(screen.getByLabelText(/Booking Reference/i), {
      target: { value: 'CP-20261207-0004' },
    })
    fireEvent.change(screen.getByLabelText(/Ticket Code/i), {
      target: { value: 'TKT-PICKUP-002' },
    })
    fireEvent.change(screen.getByLabelText(/Attendee Email or Phone/i), {
      target: { value: 'aarav@cinepulse.local' },
    })
    fireEvent.change(screen.getByLabelText(/Show ID numeric input/i), {
      target: { value: '501' },
    })
    fireEvent.change(screen.getByLabelText(/Audit Reason/i), {
      target: { value: 'short' },
    })
    fireEvent.click(screen.getByRole('button', { name: /Verify & Mark Used/i }))
    expect(await screen.findByText(/Reason must be at least 10 characters/i)).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText(/Audit Reason/i), {
      target: { value: 'Verified customer photo ID at Box Office desk 1' },
    })

    // First test generic 404 then success
    let deskCall = 0
    server.use(
      http.post('*/api/v1/admin/tickets/manual-verify', () => {
        deskCall += 1
        if (deskCall === 1) {
          return HttpResponse.json(
            { status: 404, code: 'NOT_FOUND', title: 'Not Found', detail: 'Mismatch' },
            { status: 404 },
          )
        }
        return HttpResponse.json({
          valid: true,
          ticketCode: 'TKT-PICKUP-002',
          deliveryMode: 'BOX_OFFICE_PICKUP',
          status: 'USED',
          verifiedByAdminId: 1,
          scannedAt: '2026-12-07T12:31:00Z',
        })
      }),
    )

    fireEvent.click(screen.getByRole('button', { name: /Verify & Mark Used/i }))
    const dialog1 = await screen.findByRole('dialog', { name: /Confirm Manual Desk Verification/i })
    fireEvent.click(within(dialog1).getByRole('button', { name: /Confirm & Mark Used/i }))
    expect(
      await within(dialog1).findByText(/No matching ticket found for the provided verification details/i),
    ).toBeInTheDocument()

    fireEvent.click(within(dialog1).getByRole('button', { name: /Confirm & Mark Used/i }))
    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: /Confirm Manual Desk Verification/i })).not.toBeInTheDocument(),
    )
    expect(await screen.findByText(/VERIFIED AT DESK \(BOX_OFFICE_PICKUP\)/i)).toBeInTheDocument()

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  }, 15000)
})
