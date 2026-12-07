import { Button } from '../../components/ui/Button'
import { Modal } from '../../components/ui/Modal'

export interface VenueTermsModalProps {
  open: boolean
  theatreName: string
  allowsCancellation: boolean
  seatNumbers: string[]
  submitting: boolean
  onAccept: () => void
  onCancel: () => void
}

export function VenueTermsModal({
  open,
  theatreName,
  allowsCancellation,
  seatNumbers,
  submitting,
  onAccept,
  onCancel,
}: VenueTermsModalProps) {
  return (
    <Modal
      open={open}
      onClose={onCancel}
      dismissible={!submitting}
      closeOnBackdropClick={!submitting}
      title="Terms & Conditions"
    >
      <div className="space-y-4 text-sm text-text-secondary">
        <p className="font-semibold text-text-primary">
          Venue: {theatreName} · Seats: {seatNumbers.join(', ')}
        </p>

        <ul className="list-disc space-y-2 pl-5 text-xs leading-relaxed">
          <li>
            Seats are reserved exclusively for <strong>10 minutes</strong> while you complete
            checkout and simulated payment. Uncompleted holds expire automatically.
          </li>
          <li>
            {allowsCancellation
              ? 'This venue supports ticket cancellation within the configured pre-showtime cutoff window.'
              : 'This venue marks tickets as non-cancellable once confirmed.'}
          </li>
          <li>
            Carry a valid photo ID for Box Office Pickup passes or present your Digital M-Ticket QR
            code at the auditorium entry gate.
          </li>
          <li>
            All CinePulse payments, tickets, and refunds are demonstration simulations (Mode: MOCK)
            and are not valid for commercial cinema entry.
          </li>
        </ul>

        <div className="flex items-center justify-end gap-2 border-t border-border pt-4">
          <Button variant="secondary" onClick={onCancel} disabled={submitting}>
            Cancel
          </Button>
          <Button onClick={onAccept} loading={submitting}>
            {submitting ? 'Reserving your seats...' : 'Accept'}
          </Button>
        </div>
      </div>
    </Modal>
  )
}
