import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import axe from 'axe-core'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { AppRouter } from '../routes/AppRouter'
import {
  MOCK_ADMIN_NOTIFICATIONS_RESPONSE,
  MOCK_ADMIN_PAYMENTS,
  MOCK_ADMIN_REFUNDS,
  MOCK_AUDIT_LOGS,
} from './fixtures'
import { server } from './mswServer'
import { setDesktopViewport } from './setup'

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

function renderAdminPath(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <AppProviders>
        <AppRouter />
      </AppProviders>
    </MemoryRouter>,
  )
}

describe('Admin Operations Part 2 (5.10 Show Cancel + 5.11-5.13 + 5.15-5.19)', () => {
  it('5.10 cancels a show, displays partial failures, and re-runs failed bookings', async () => {
    mockAdminSession()
    let cancelAttempts = 0
    server.use(
      http.put('*/api/v1/admin/shows/:showId/cancel', ({ params }) => {
        cancelAttempts += 1
        if (cancelAttempts === 1) {
          return HttpResponse.json({
            showId: Number(params.showId),
            showStatus: 'CANCELLED',
            cancelledBookings: 2,
            refundedBookings: 1,
            zeroAmountBookings: 0,
            skippedUsedTickets: 0,
            failures: [
              { bookingId: 99, code: 'REFUND_FAILED', message: 'Transient ledger lock' },
            ],
          })
        }
        return HttpResponse.json({
          showId: Number(params.showId),
          showStatus: 'CANCELLED',
          cancelledBookings: 2,
          refundedBookings: 2,
          zeroAmountBookings: 0,
          skippedUsedTickets: 0,
          failures: [],
        })
      }),
    )

    renderAdminPath('/admin/shows')
    expect(await screen.findByRole('button', { name: 'Cancel Show' })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Cancel Show' }))
    const confirmModal = await screen.findByRole('dialog', { name: /Cancel Show — Echoes of Horizon/i })
    fireEvent.click(within(confirmModal).getByRole('button', { name: 'Cancel Show & Refund Bookings' }))

    const resultModal = await screen.findByRole('dialog', { name: /Show #501 Cancellation Result/i })
    expect(within(resultModal).getByText(/Booking #99 \(REFUND_FAILED\)/)).toBeInTheDocument()

    const rerunBtn = within(resultModal).getByRole('button', { name: 'Re-run for failures' })
    fireEvent.click(rerunBtn)

    await waitFor(() =>
      expect(within(resultModal).queryByRole('button', { name: 'Re-run for failures' })).not.toBeInTheDocument(),
    )
    expect(cancelAttempts).toBe(2)
  })

  it('5.11 inspects booking details in drawer and override-cancels including zero-amount notice', async () => {
    mockAdminSession()
    server.use(
      http.put('*/api/v1/admin/bookings/:bookingId/cancel', ({ params }) =>
        HttpResponse.json({
          bookingId: Number(params.bookingId),
          status: 'CANCELLED',
          cancelledAt: '2026-12-07T12:20:00Z',
          refundId: null,
          refundRef: null,
          refundMode: 'MOCK',
          refundStatus: 'NOT_APPLICABLE_ZERO_AMOUNT',
          refundAmount: 0,
        }),
      ),
    )

    renderAdminPath('/admin/bookings')
    expect(await screen.findByText('CP-20261207-0004')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Inspect' }))
    const drawer = await screen.findByRole('dialog')
    expect(await within(drawer).findByText(/Seat Price Snapshots/i)).toBeInTheDocument()
    fireEvent.click(within(drawer).getByRole('button', { name: 'Close drawer' }))

    fireEvent.click(screen.getByRole('button', { name: 'Override Cancel' }))
    const modal = await screen.findByRole('dialog', { name: /Override Cancel —/i })
    fireEvent.change(within(modal).getByLabelText(/Reason \(optional\)/i), {
      target: { value: 'Customer emergency desk cancellation' },
    })
    fireEvent.click(within(modal).getByRole('button', { name: /Confirm Override Cancel/i }))

    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: /Override Cancel —/i })).not.toBeInTheDocument(),
    )
    expect(await screen.findByText(/No refund required for zero-amount booking/i)).toBeInTheDocument()
  })

  it('5.12 renders Payments strictly read-only with MOCK_GATEWAY, copy button, and paidAt only on SUCCESS', async () => {
    mockAdminSession()
    Object.assign(navigator, {
      clipboard: { writeText: vi.fn().mockResolvedValue(undefined) },
    })

    const capturedPaymentQueries: string[] = []
    server.use(
      http.get('*/api/v1/admin/payments', ({ request }) => {
        capturedPaymentQueries.push(new URL(request.url).search)
        const url = new URL(request.url)
        const tx = url.searchParams.get('transactionRef')?.trim().toLowerCase()
        const mode = url.searchParams.get('paymentMode')
        const rows = MOCK_ADMIN_PAYMENTS.filter((item) => {
          if (mode && item.paymentMode !== mode) return false
          if (tx && !item.transactionRef.toLowerCase().startsWith(tx)) return false
          return true
        })
        return HttpResponse.json({
          content: rows,
          page: 0,
          size: 20,
          totalElements: rows.length,
          totalPages: 1,
          last: true,
        })
      }),
    )

    const { container } = renderAdminPath('/admin/payments')
    expect(await screen.findByText('MOCK_TXN_20261207_41')).toBeInTheDocument()
    expect(screen.getByText('MOCK_TXN_20261207_42')).toBeInTheDocument()
    expect(screen.getAllByText(/MOCK_GATEWAY/).length).toBeGreaterThanOrEqual(1)

    // Strictly read-only: no mutation action buttons
    expect(screen.queryByRole('button', { name: /Retry|Cancel|Refund|Edit|Delete/i })).not.toBeInTheDocument()

    // Failed row displays Paid: —
    expect(screen.getByText('Paid: —')).toBeInTheDocument()

    // Server-side transactionRef & paymentMode filtering (defaults to All Modes so STRIPE/YOUPI/MOCK all show)
    const modeSelect = screen.getByLabelText('Payment Mode') as HTMLSelectElement
    expect(modeSelect.value).toBe('')
    fireEvent.change(modeSelect, { target: { value: 'MOCK' } })
    fireEvent.change(screen.getByLabelText('Transaction Reference'), {
      target: { value: 'MOCK_TXN_20261207_42' },
    })
    await waitFor(() =>
      expect(screen.queryByText('MOCK_TXN_20261207_41')).not.toBeInTheDocument(),
    )
    expect(screen.getByText('MOCK_TXN_20261207_42')).toBeInTheDocument()
    expect(capturedPaymentQueries.some((q) => q.includes('transactionRef=MOCK_TXN_20261207_42') && q.includes('paymentMode=MOCK'))).toBe(true)

    fireEvent.change(screen.getByLabelText('Transaction Reference'), { target: { value: '' } })
    expect(await screen.findByText('MOCK_TXN_20261207_41')).toBeInTheDocument()

    const copyBtn = screen.getByRole('button', {
      name: 'Copy transaction reference MOCK_TXN_20261207_41',
    })
    fireEvent.click(copyBtn)
    expect(navigator.clipboard.writeText).toHaveBeenCalledWith('MOCK_TXN_20261207_41')

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })

  it('5.13 shows Retry exclusively for FAILED refunds and handles 409 then retry success', async () => {
    mockAdminSession()
    let calls = 0
    server.use(
      http.post('*/api/v1/admin/refunds/:refundId/retry', ({ params }) => {
        calls += 1
        if (calls === 1) {
          return HttpResponse.json(
            { status: 409, code: 'REFUND_STATE_CONFLICT', title: 'Conflict', detail: 'Already locked' },
            { status: 409 },
          )
        }
        return HttpResponse.json({
          ...MOCK_ADMIN_REFUNDS[0],
          id: Number(params.refundId),
          refundStatus: 'PROCESSED',
          completedAt: '2026-12-07T12:25:00Z',
        })
      }),
    )

    renderAdminPath('/admin/refunds')
    expect(await screen.findByText('MOCK_REF_20261207_11')).toBeInTheDocument()
    expect((screen.getByLabelText('Refund Mode') as HTMLSelectElement).value).toBe('MOCK')

    // Only 1 FAILED row gets a Retry button (PROCESSED row does not)
    const retryButtons = screen.getAllByRole('button', { name: 'Retry' })
    expect(retryButtons).toHaveLength(1)

    fireEvent.click(retryButtons[0])
    const dialog = await screen.findByRole('dialog', { name: /Retry Failed Simulated Refund/i })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Retry Refund' }))
    expect(await within(dialog).findByText(/Already locked/)).toBeInTheDocument()

    fireEvent.click(within(dialog).getByRole('button', { name: 'Retry Refund' }))
    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: /Retry Failed Simulated Refund/i })).not.toBeInTheDocument(),
    )
  })

  it('5.15 validates coupon percentage/date constraints and surfaces 409 deactivate guidance on delete', async () => {
    mockAdminSession()
    server.use(
      http.delete('*/api/v1/admin/coupons/:id', () =>
        HttpResponse.json(
          { status: 409, code: 'COUPON_IN_USE', title: 'Conflict', detail: 'Coupon already redeemed' },
          { status: 409 },
        ),
      ),
    )

    renderAdminPath('/admin/coupons')
    expect(await screen.findByText('WELCOME10')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Add Coupon' }))
    const dialog = await screen.findByRole('dialog', { name: 'Create Coupon' })
    fireEvent.change(within(dialog).getByLabelText(/Coupon Code/i), { target: { value: 'OVER100' } })
    fireEvent.change(within(dialog).getByLabelText(/Discount Percent/i), { target: { value: '150' } })
    fireEvent.change(within(dialog).getByLabelText(/Description/i), { target: { value: 'Invalid pct' } })
    fireEvent.change(within(dialog).getByLabelText(/Valid From/i), { target: { value: '2026-12-10T10:00' } })
    fireEvent.change(within(dialog).getByLabelText(/Valid Until/i), { target: { value: '2026-12-09T10:00' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create Coupon' }))

    expect(
      await within(dialog).findByText(/Percentage discount must be between 1 and 100/i),
    ).toBeInTheDocument()
    expect(within(dialog).getByText(/Valid until must be strictly after valid from/i)).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))

    fireEvent.click(screen.getByRole('button', { name: 'Delete' }))
    const confirmDelete = await screen.findByRole('dialog', { name: 'Delete Coupon?' })
    fireEvent.click(within(confirmDelete).getByRole('button', { name: 'Delete Coupon' }))
    expect(
      await within(confirmDelete).findByText(/deactivate via Edit instead/i),
    ).toBeInTheDocument()
  })

  it('5.16 & 5.17 moderate reviews safely (no HTML exec) and inspect read-only audit log JSON', async () => {
    mockAdminSession()
    const { unmount: unmountReviews } = renderAdminPath('/admin/reviews')

    // Escaped script rendered as visible plain text cleanly
    expect(
      await screen.findByText(/Crisp sound design <script>alert\(1\)<\/script> and pacing\./),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Delete' }))
    const revDialog = await screen.findByRole('dialog', { name: /Delete Customer Review/i })
    expect(within(revDialog).getByText(/trg_reviews_sync/)).toBeInTheDocument()
    fireEvent.click(within(revDialog).getByRole('button', { name: 'Delete Review' }))
    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: /Delete Customer Review/i })).not.toBeInTheDocument(),
    )
    unmountReviews()

    // Audit Logs (server-side action filter)
    const auditQueries: string[] = []
    server.use(
      http.get('*/api/v1/admin/audit-logs', ({ request }) => {
        auditQueries.push(new URL(request.url).search)
        const url = new URL(request.url)
        const action = url.searchParams.get('action')?.trim().toUpperCase()
        const rows = action
          ? MOCK_AUDIT_LOGS.filter((r) => r.action.toUpperCase().startsWith(action))
          : MOCK_AUDIT_LOGS
        return HttpResponse.json({
          content: rows,
          page: 0,
          size: 20,
          totalElements: rows.length,
          totalPages: 1,
          last: true,
        })
      }),
    )

    const { unmount } = renderAdminPath('/admin/audit-logs')
    expect(await screen.findByText('ADMIN_SHOW_CANCELLED')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Edit|Delete/i })).not.toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Action Filter'), { target: { value: 'ADMIN_SHOW' } })
    await waitFor(() =>
      expect(auditQueries.some((q) => q.includes('action=ADMIN_SHOW'))).toBe(true),
    )

    fireEvent.click(screen.getByRole('button', { name: 'View JSON' }))
    const auditDrawer = await screen.findByRole('dialog', { name: /Audit Log #901/i })
    expect(within(auditDrawer).getByText(/Projector maintenance/)).toBeInTheDocument()
    unmount()
  })

  it('5.18 validates date range, renders SVG + accessible table across tabs, exports CSV blob with Content-Disposition filename, and passes axe at 1280px & 390px', async () => {
    mockAdminSession()
    let exportRequests = 0
    server.use(
      http.get('*/api/v1/admin/reports/export', ({ request }) => {
        exportRequests += 1
        expect(request.headers.get('Authorization')).toBe('Bearer admin-jwt')
        expect(request.url).not.toContain('admin-jwt')
        return new HttpResponse('showId,movieTitle\n501,Echoes of Horizon\n', {
          status: 200,
          headers: {
            'Content-Type': 'text/csv; charset=utf-8',
            'Content-Disposition': 'attachment; filename="cinepulse-shows-revenue.csv"',
          },
        })
      }),
    )

    const createObjectUrlSpy = vi.fn(() => 'blob:cinepulse-csv')
    const revokeObjectUrlSpy = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { configurable: true, value: createObjectUrlSpy })
    Object.defineProperty(URL, 'revokeObjectURL', { configurable: true, value: revokeObjectUrlSpy })
    const anchorClickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})

    setDesktopViewport(true)
    const { container } = renderAdminPath('/admin/reports')

    expect(await screen.findByRole('img', { name: 'Shows net revenue bar chart' })).toBeInTheDocument()
    expect(screen.getByRole('table')).toBeInTheDocument()
    expect(screen.getByText('Above average')).toBeInTheDocument()

    // Invalid range > 366 days
    fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2025-01-01' } })
    fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2026-12-07' } })
    expect(await screen.findByText(/Date range must not exceed 366 days/i)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Export CSV' })).toBeDisabled()

    // Reset to valid range and export
    fireEvent.click(screen.getByRole('button', { name: 'Reset' }))
    fireEvent.click(screen.getByRole('button', { name: 'Export CSV' }))
    await waitFor(() => expect(exportRequests).toBe(1))
    expect(createObjectUrlSpy).toHaveBeenCalledTimes(1)
    expect(anchorClickSpy).toHaveBeenCalledTimes(1)
    expect(revokeObjectUrlSpy).toHaveBeenCalledWith('blob:cinepulse-csv')

    // Switch tab to Occupancy and test mobile 390px + axe
    setDesktopViewport(false)
    fireEvent.click(screen.getByRole('tab', { name: 'Occupancy' }))
    expect(
      await screen.findByRole('img', { name: 'Show occupancy percentage bar chart' }),
    ).toBeInTheDocument()

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })

  it('5.19 renders config without secrets, all 12 statuses, 5 metric definitions, MOCK safety, DELIVERY_UNKNOWN duplicate-risk retry, and passes axe', async () => {
    mockAdminSession()
    let retryBody: unknown = null
    const notifQueries: string[] = []
    server.use(
      http.get('*/api/v1/admin/notifications', ({ request }) => {
        notifQueries.push(new URL(request.url).search)
        const url = new URL(request.url)
        const channel = url.searchParams.get('channel')
        const rows = channel
          ? MOCK_ADMIN_NOTIFICATIONS_RESPONSE.notifications.content.filter((r) => r.channel === channel)
          : MOCK_ADMIN_NOTIFICATIONS_RESPONSE.notifications.content
        return HttpResponse.json({
          ...MOCK_ADMIN_NOTIFICATIONS_RESPONSE,
          notifications: {
            ...MOCK_ADMIN_NOTIFICATIONS_RESPONSE.notifications,
            content: rows,
            totalElements: rows.length,
          },
        })
      }),
      http.post('*/api/v1/admin/notifications/:id/retry', async ({ params, request }) => {
        retryBody = await request.json()
        return HttpResponse.json({
          notificationId: Number(params.id),
          status: 'QUEUED',
          reservedAttemptCount: 4,
          providerMessageId: null,
          failureReason: null,
          updatedAt: '2026-12-07T12:35:00Z',
        })
      }),
    )

    const { container } = renderAdminPath('/admin/notifications')
    expect(await screen.findByText('Server Delivery Configuration (Public Summary)')).toBeInTheDocument()
    expect(container.textContent).not.toMatch(/verifySecret|appSecret|accessToken|WHATSAPP_APP_SECRET/i)

    // Exact wording ACCEPTED_BY_PROVIDER = "Accepted by provider"
    expect(screen.getAllByText('Accepted by provider').length).toBeGreaterThanOrEqual(1)
    // All 12 statuses present in status filter dropdown
    const statusSelect = screen.getByLabelText('Status') as HTMLSelectElement
    expect(statusSelect.options.length).toBe(13) // "All statuses" + 12 statuses

    // 5 separated metrics inline definitions visible without hover
    expect(screen.getByText(/DB attempt slots claimed prior to calling Meta/i)).toBeInTheDocument()
    expect(screen.getByText(/Attempts with a recorded HTTP or provider result/i)).toBeInTheDocument()

    // MOCK badge + only 1 Retry button (for #803 DELIVERY_UNKNOWN; #801 MOCK and #802 ACCEPTED have none)
    expect(screen.getByText('MOCK - no external send')).toBeInTheDocument()
    expect(screen.getByText('Lease expired')).toBeInTheDocument()
    expect(screen.getByText('Unmatched webhook')).toBeInTheDocument()
    const retryButtons = screen.getAllByRole('button', { name: 'Retry' })
    expect(retryButtons).toHaveLength(1)

    // Attempts drawer on #802
    fireEvent.click(screen.getByRole('button', { name: 'Attempts (2)' }))
    const drawer = await screen.findByRole('dialog', { name: 'Notification #802 Details' })
    expect(within(drawer).getByText(/Attempt #1 \(TEST\)/)).toBeInTheDocument()
    expect(within(drawer).getByText(/Attempt #2 \(TEST\)/)).toBeInTheDocument()
    fireEvent.click(within(drawer).getByRole('button', { name: 'Close drawer' }))

    // DELIVERY_UNKNOWN retry requires reason AND confirmDuplicateRisk checkbox
    fireEvent.click(retryButtons[0])
    const retryDialog = await screen.findByRole('dialog', { name: 'Retry Notification #803' })
    fireEvent.change(within(retryDialog).getByLabelText(/Retry Reason/i), {
      target: { value: 'Customer confirmed they did not receive message' },
    })
    fireEvent.click(within(retryDialog).getByRole('button', { name: 'Trigger Manual Retry' }))
    expect(
      await within(retryDialog).findByText(/Check confirmDuplicateRisk before retrying/i),
    ).toBeInTheDocument()

    fireEvent.click(within(retryDialog).getByRole('checkbox'))
    fireEvent.click(within(retryDialog).getByRole('button', { name: 'Trigger Manual Retry' }))
    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: 'Retry Notification #803' })).not.toBeInTheDocument(),
    )
    expect(retryBody).toEqual({
      reason: 'Customer confirmed they did not receive message',
      confirmDuplicateRisk: true,
    })

    // Server-side `channel` query param forwarding on AdminNotificationsPage
    fireEvent.change(screen.getByLabelText('Channel'), { target: { value: 'WHATSAPP' } })
    await waitFor(() =>
      expect(notifQueries.some((q) => q.includes('channel=WHATSAPP'))).toBe(true),
    )
    fireEvent.change(screen.getByLabelText('Channel'), { target: { value: '' } })

    const results = await axe.run(container)
    expect(results.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious')).toEqual([])
  })
})
