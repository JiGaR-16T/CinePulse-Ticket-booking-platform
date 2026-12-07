import { Link } from 'react-router-dom'
import { Button } from '../../components/ui/Button'
import { Modal } from '../../components/ui/Modal'

export interface HoldExpiredModalProps {
  open: boolean
  showId: number | null
  onChooseSeatsAgain: () => void
}

export function HoldExpiredModal({
  open,
  showId,
  onChooseSeatsAgain,
}: HoldExpiredModalProps) {
  return (
    <Modal
      open={open}
      onClose={() => {}}
      dismissible={false}
      closeOnBackdropClick={false}
      title="Your 10-minute seat hold has expired"
      size="sm"
    >
      <div className="space-y-4">
        <p className="text-sm text-text-secondary">
          Your held seats were automatically released back to the auditorium map when the
          10-minute reservation timer ended. Please choose seats again to continue.
        </p>

        <div className="flex flex-col gap-2 sm:flex-row sm:justify-end">
          <Link
            to="/movies"
            className="inline-flex h-10 items-center justify-center rounded-lg border border-border-strong bg-surface px-4 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
          >
            Browse Movies
          </Link>
          <Button onClick={onChooseSeatsAgain} disabled={!showId}>
            Choose Seats Again
          </Button>
        </div>
      </div>
    </Modal>
  )
}
