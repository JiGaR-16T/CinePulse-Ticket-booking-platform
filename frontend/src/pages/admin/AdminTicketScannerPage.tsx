import { type FormEvent, useCallback, useRef, useState } from 'react'
import { listAdminShows, manualVerifyTicket, validateTicketQr } from '../../api'
import { useToast } from '../../app/toast-context'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import { Tabs, type TabItem } from '../../components/ui/Tabs'
import { ConfirmDialog, KeyValueList, QrCameraScanner } from '../../features/admin'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'

interface ScanOutcomeCard {
  source: 'QR' | 'DESK'
  valid: boolean
  title: string
  detail: string
  ticketCode?: string
  movieTitle?: string
  seats?: string[]
  deliveryMode?: string
  scannedAt?: string
}

interface RecentScanItem {
  id: string
  source: 'QR' | 'DESK'
  valid: boolean
  ticketCode: string
  summary: string
  at: string
}

function mapQrError(err: unknown): { title: string; detail: string } {
  const apiErr = isApiError(err) ? err : normalizeApiError(err)
  if (apiErr.code === 'PICKUP_TICKET_NOT_SCANNABLE') {
    return {
      title: 'Box-Office Pickup Pass Rejected',
      detail: 'BOX_OFFICE_PICKUP tickets have no scannable QR; verify using the Box Office / Manual Desk tab.',
    }
  }
  if (apiErr.code === 'TICKET_ALREADY_USED' || apiErr.status === 409) {
    if (apiErr.code === 'TICKET_VOIDED') {
      return { title: 'Ticket Voided (Invalid for Entry)', detail: apiErr.detail }
    }
    if (apiErr.code === 'TICKET_ALREADY_USED') {
      return { title: 'Duplicate Scan — Already Used', detail: apiErr.detail }
    }
    return { title: 'Ticket Cannot Be Admitted', detail: apiErr.detail }
  }
  if (apiErr.code === 'INVALID_QR_PAYLOAD' || apiErr.status === 400) {
    return { title: 'Invalid or Tampered QR Ticket', detail: apiErr.detail }
  }
  return { title: 'QR Validation Failed', detail: apiErr.detail }
}

export function AdminTicketScannerPage() {
  const { showToast } = useToast()
  const [activeTab, setActiveTab] = useState<'gate' | 'desk'>('gate')

  // Gate QR state (never persists raw qrPayload in storage or UI state post-submit)
  const [cameraEnabled, setCameraEnabled] = useState(false)
  const [cameraError, setCameraError] = useState<string | null>(null)
  const [manualQrInput, setManualQrInput] = useState('')
  const [qrSubmitting, setQrSubmitting] = useState(false)
  const qrInFlightRef = useRef(false)
  const [outcomeCard, setOutcomeCard] = useState<ScanOutcomeCard | null>(null)
  const [recentScans, setRecentScans] = useState<RecentScanItem[]>([])

  // Manual Desk / Box Office form state
  const [bookingRef, setBookingRef] = useState('')
  const [ticketCode, setTicketCode] = useState('')
  const [attendee, setAttendee] = useState('')
  const [showIdInput, setShowIdInput] = useState('')
  const [reason, setReason] = useState('')
  const [deskFieldErrors, setDeskFieldErrors] = useState<Record<string, string>>({})
  const [deskConfirmOpen, setDeskConfirmOpen] = useState(false)
  const [deskSubmitting, setDeskSubmitting] = useState(false)
  const [deskError, setDeskError] = useState<string | null>(null)

  const showsState = useAsync(
    useCallback((signal) => listAdminShows({ status: 'SCHEDULED', page: 0, size: 50 }, signal), []),
    [],
  )

  const pushRecentScan = useCallback((item: Omit<RecentScanItem, 'id' | 'at'>) => {
    const entry: RecentScanItem = {
      ...item,
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      at: new Date().toISOString(),
    }
    setRecentScans((prev) => [entry, ...prev].slice(0, 15))
  }, [])

  const submitQrPayload = useCallback(
    async (rawPayload: string) => {
      const cleaned = rawPayload.trim()
      if (!cleaned || qrInFlightRef.current) return
      qrInFlightRef.current = true
      setQrSubmitting(true)

      try {
        const res = await validateTicketQr({ qrPayload: cleaned })
        if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
          navigator.vibrate(100)
        }
        setOutcomeCard({
          source: 'QR',
          valid: true,
          title: 'VALID ENTRY — M-Ticket Admitted',
          detail: 'Ticket verified via HMAC-SHA256 signature and marked USED.',
          ticketCode: res.ticketCode,
          movieTitle: res.movieTitle,
          seats: res.seats,
          deliveryMode: 'M_TICKET',
          scannedAt: res.scannedAt,
        })
        pushRecentScan({
          source: 'QR',
          valid: true,
          ticketCode: res.ticketCode,
          summary: `${res.movieTitle} (${res.seats.join(', ')})`,
        })
        showToast({ title: `Admitted ${res.ticketCode}`, variant: 'success' })
      } catch (err) {
        const mapped = mapQrError(err)
        setOutcomeCard({
          source: 'QR',
          valid: false,
          title: mapped.title,
          detail: mapped.detail,
        })
        pushRecentScan({
          source: 'QR',
          valid: false,
          ticketCode: '—',
          summary: mapped.title,
        })
      } finally {
        qrInFlightRef.current = false
        setQrSubmitting(false)
      }
    },
    [pushRecentScan, showToast],
  )

  const handleManualQrSubmit = (e: FormEvent) => {
    e.preventDefault()
    const payload = manualQrInput.trim()
    setManualQrInput('')
    if (!payload) return
    void submitQrPayload(payload)
  }

  const handleOpenDeskConfirm = (e: FormEvent) => {
    e.preventDefault()
    const errors: Record<string, string> = {}
    const parsedShowId = Number.parseInt(showIdInput, 10)
    if (!bookingRef.trim()) errors.bookingReference = 'Booking reference is required'
    if (!ticketCode.trim()) errors.ticketCode = 'Ticket code is required'
    if (!attendee.trim()) errors.attendeeEmailOrPhone = 'Attendee email or phone is required'
    if (!Number.isFinite(parsedShowId) || parsedShowId <= 0) errors.showId = 'Select or enter a Show ID'
    if (reason.trim().length < 10) {
      errors.reason = 'Reason must be at least 10 characters for audit compliance'
    }

    if (Object.keys(errors).length > 0) {
      setDeskFieldErrors(errors)
      return
    }
    setDeskFieldErrors({})
    setDeskError(null)
    setDeskConfirmOpen(true)
  }

  const handleConfirmDeskVerify = async () => {
    const parsedShowId = Number.parseInt(showIdInput, 10)
    setDeskSubmitting(true)
    setDeskError(null)
    try {
      const res = await manualVerifyTicket({
        bookingReference: bookingRef.trim().toUpperCase(),
        ticketCode: ticketCode.trim().toUpperCase(),
        attendeeEmailOrPhone: attendee.trim(),
        showId: parsedShowId,
        reason: reason.trim(),
      })
      setDeskConfirmOpen(false)
      setOutcomeCard({
        source: 'DESK',
        valid: true,
        title: `VERIFIED AT DESK (${res.deliveryMode})`,
        detail: `Marked USED by Admin #${res.verifiedByAdminId}.`,
        ticketCode: res.ticketCode,
        deliveryMode: res.deliveryMode,
        scannedAt: res.scannedAt,
      })
      pushRecentScan({
        source: 'DESK',
        valid: true,
        ticketCode: res.ticketCode,
        summary: `Manual Desk (${res.deliveryMode})`,
      })
      showToast({ title: `Desk verified ${res.ticketCode}`, variant: 'success' })
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      const message =
        apiErr.status === 404
          ? 'No matching ticket found for the provided verification details'
          : apiErr.detail
      setDeskError(message)
      setOutcomeCard({
        source: 'DESK',
        valid: false,
        title: apiErr.status === 404 ? 'Verification Mismatch' : 'Verification Blocked',
        detail: message,
      })
      pushRecentScan({
        source: 'DESK',
        valid: false,
        ticketCode: ticketCode.trim().toUpperCase() || '—',
        summary: message,
      })
    } finally {
      setDeskSubmitting(false)
    }
  }

  const tabs: TabItem[] = [
    {
      id: 'gate',
      label: 'Gate QR Scan (M-Ticket)',
      content: (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="text-xs text-text-secondary">
              Accepts signed M_TICKET QR passes only. BOX_OFFICE_PICKUP passes must use Manual
              Desk.
            </p>
            <Button
              variant={cameraEnabled ? 'danger' : 'primary'}
              onClick={() => {
                setCameraError(null)
                setCameraEnabled((prev) => !prev)
              }}
            >
              {cameraEnabled ? 'Stop Camera' : 'Start Camera'}
            </Button>
          </div>

          <QrCameraScanner
            enabled={cameraEnabled}
            onResult={(payload) => void submitQrPayload(payload)}
            onError={setCameraError}
          />

          {cameraError && (
            <p role="alert" className="text-xs font-medium text-warning">
              {cameraError}
            </p>
          )}

          <form onSubmit={handleManualQrSubmit} className="space-y-2 rounded-xl border border-border bg-surface p-4">
            <div className="flex flex-col gap-2 sm:flex-row sm:items-end">
              <div className="flex-1">
                <FormField
                  label="Manual Paste or USB Keyboard-Wedge Scanner"
                  htmlFor="manual-qr-input"
                  hint="Paste signed QR text or scan with USB hardware wedge (submits on Enter and clears immediately)."
                >
                  <Input
                    id="manual-qr-input"
                    value={manualQrInput}
                    onChange={(e) => setManualQrInput(e.target.value)}
                    placeholder="Scan with USB scanner or paste QR payload…"
                    autoComplete="off"
                  />
                </FormField>
              </div>
              <Button type="submit" variant="secondary" loading={qrSubmitting}>
                Validate QR
              </Button>
            </div>
          </form>
        </div>
      ),
    },
    {
      id: 'desk',
      label: 'Box Office / Manual Desk',
      content: (
        <form onSubmit={handleOpenDeskConfirm} className="space-y-4 rounded-xl border border-border bg-surface p-4" noValidate>
          <p className="text-xs text-text-secondary">
            Multi-factor redemption for BOX_OFFICE_PICKUP passes and M_TICKET supervisor fallback.
          </p>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <FormField
              label="Booking Reference"
              htmlFor="desk-booking-ref"
              required
              error={deskFieldErrors.bookingReference}
            >
              <Input
                id="desk-booking-ref"
                value={bookingRef}
                onChange={(e) => setBookingRef(e.target.value)}
                placeholder="CP-20261207-XXXXXX"
                invalid={Boolean(deskFieldErrors.bookingReference)}
              />
            </FormField>

            <FormField
              label="Ticket Code"
              htmlFor="desk-ticket-code"
              required
              error={deskFieldErrors.ticketCode}
            >
              <Input
                id="desk-ticket-code"
                value={ticketCode}
                onChange={(e) => setTicketCode(e.target.value)}
                placeholder="TKT-..."
                invalid={Boolean(deskFieldErrors.ticketCode)}
              />
            </FormField>

            <FormField
              label="Attendee Email or Phone"
              htmlFor="desk-attendee"
              required
              error={deskFieldErrors.attendeeEmailOrPhone}
            >
              <Input
                id="desk-attendee"
                value={attendee}
                onChange={(e) => setAttendee(e.target.value)}
                placeholder="customer@cinepulse.local or +91..."
                invalid={Boolean(deskFieldErrors.attendeeEmailOrPhone)}
              />
            </FormField>

            <FormField
              label="Scheduled Show"
              htmlFor="desk-show-select"
              required
              error={deskFieldErrors.showId}
            >
              <div className="flex gap-2">
                <Select
                  id="desk-show-select"
                  value={showIdInput}
                  onChange={(e) => setShowIdInput(e.target.value)}
                >
                  <option value="">Select show or enter ID</option>
                  {(showsState.data?.content ?? []).map((sh) => (
                    <option key={sh.id} value={sh.id}>
                      #{sh.id} · {sh.movie.title} ({sh.theater.name})
                    </option>
                  ))}
                </Select>
                <Input
                  aria-label="Show ID numeric input"
                  type="number"
                  min={1}
                  placeholder="ID"
                  value={showIdInput}
                  onChange={(e) => setShowIdInput(e.target.value)}
                  className="w-24"
                />
              </div>
            </FormField>
          </div>

          <FormField
            label="Audit Reason (min 10 characters)"
            htmlFor="desk-reason"
            required
            error={deskFieldErrors.reason}
          >
            <Input
              id="desk-reason"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="e.g. Box office ID check completed at Gate 2"
              invalid={Boolean(deskFieldErrors.reason)}
            />
          </FormField>

          <div className="flex justify-end">
            <Button type="submit" variant="primary" loading={deskSubmitting}>
              Verify &amp; Mark Used
            </Button>
          </div>
        </form>
      ),
    },
  ]

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-text-primary">
          Digital Ticket Scanner &amp; Desk Verify
        </h1>
        <p className="text-sm text-text-secondary">
          Validate signed M-Ticket QR passes at the gate or redeem Box Office passes cleanly
        </p>
      </div>

      {outcomeCard && (
        <Card
          role="status"
          aria-live="polite"
          className={
            outcomeCard.valid
              ? 'border-2 border-seat-available bg-success-bg p-5'
              : 'border-2 border-danger bg-danger-bg p-5'
          }
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2
              className={
                outcomeCard.valid
                  ? 'text-lg font-extrabold text-success'
                  : 'text-lg font-extrabold text-danger'
              }
            >
              {outcomeCard.title}
            </h2>
            <Badge variant={outcomeCard.valid ? 'success' : 'danger'}>
              {outcomeCard.valid ? 'ADMIT' : 'REJECTED'} ({outcomeCard.source})
            </Badge>
          </div>
          <p className="mt-1 text-sm text-text-primary">{outcomeCard.detail}</p>
          {outcomeCard.ticketCode && (
            <div className="mt-3">
              <KeyValueList
                items={[
                  { label: 'Ticket Code', value: outcomeCard.ticketCode },
                  ...(outcomeCard.movieTitle ? [{ label: 'Movie', value: outcomeCard.movieTitle }] : []),
                  ...(outcomeCard.seats?.length
                    ? [{ label: 'Seats', value: outcomeCard.seats.join(', ') }]
                    : []),
                  ...(outcomeCard.scannedAt
                    ? [{ label: 'Scanned (UTC)', value: formatUtcInstant(outcomeCard.scannedAt, 'UTC') }]
                    : []),
                ]}
              />
            </div>
          )}
        </Card>
      )}

      <Tabs
        ariaLabel="Ticket verification modes"
        items={tabs}
        activeId={activeTab}
        onChange={(next) => {
          const mode = next as 'gate' | 'desk'
          setActiveTab(mode)
          if (mode !== 'gate') {
            setCameraEnabled(false)
          }
        }}
      />

      <Card className="p-4">
        <div className="mb-2 flex items-center justify-between">
          <h2 className="text-sm font-bold text-text-primary">Recent Scans (Session Memory Only)</h2>
          <span className="text-xs text-text-muted">{recentScans.length} recorded</span>
        </div>
        {recentScans.length === 0 ? (
          <p className="text-xs text-text-muted">No scans recorded in this session yet.</p>
        ) : (
          <ul className="divide-y divide-border text-xs">
            {recentScans.map((scan) => (
              <li key={scan.id} className="flex flex-wrap items-center justify-between gap-2 py-2">
                <div className="flex items-center gap-2">
                  <Badge variant={scan.valid ? 'success' : 'danger'}>
                    {scan.valid ? 'VALID' : 'REJECTED'}
                  </Badge>
                  <span className="font-mono font-semibold text-text-primary">{scan.ticketCode}</span>
                  <span className="text-text-secondary">{scan.summary}</span>
                </div>
                <span className="text-text-muted">
                  {scan.source} · {formatUtcInstant(scan.at, 'UTC')}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Card>

      <ConfirmDialog
        open={deskConfirmOpen}
        onClose={() => !deskSubmitting && setDeskConfirmOpen(false)}
        onConfirm={handleConfirmDeskVerify}
        title="Confirm Manual Desk Verification?"
        description={`Verify ticket ${ticketCode.trim().toUpperCase()} on booking ${bookingRef.trim().toUpperCase()} for show #${showIdInput}?`}
        consequence="Marks the ticket USED atomically and logs TICKET_MANUAL_VERIFY with your admin ID and audit reason."
        confirmLabel="Confirm & Mark Used"
        variant="primary"
        loading={deskSubmitting}
        error={deskError}
      />
    </div>
  )
}

export default AdminTicketScannerPage
