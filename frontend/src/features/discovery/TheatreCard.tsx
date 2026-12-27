import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import { Modal } from '../../components/ui/Modal'
import type { TheaterSummaryDto } from '../../types'
import { ChipList } from './ChipList'

const FACILITY_LABELS: Record<string, string> = {
  PARKING: 'Parking',
  FOOD_COURT: 'Food Court',
  WHEELCHAIR_ACCESS: 'Wheelchair Access',
  DOLBY_ATMOS: 'Dolby Atmos',
  LASER_PROJECTION: 'Laser Projection',
  RECLINER_SEATS: 'Recliner Seats',
  M_TICKET: 'M-Ticket',
  ONLINE_FOOD_ORDER: 'Food Pre-Order',
}

export interface TheatreCardProps {
  theater: TheaterSummaryDto
}

export function TheatreCard({ theater }: TheatreCardProps) {
  const [infoOpen, setInfoOpen] = useState(false)
  const facilityLabels = (theater.facilities ?? []).map((f) => FACILITY_LABELS[f] ?? f)

  return (
    <>
      <Card className="flex flex-col justify-between gap-4 transition-all duration-150 hover:border-border-strong hover:shadow-[var(--shadow-elevated)]">
        <div className="space-y-2.5">
          <div className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between">
            <div className="min-w-0 flex-1">
              <div className="flex items-start gap-1.5 sm:items-center">
                <h3 className="break-words text-base font-bold leading-snug text-text-primary sm:truncate">
                  {theater.name}
                </h3>
                <button
                  type="button"
                  onClick={() => setInfoOpen(true)}
                  aria-label={`Venue details for ${theater.name}`}
                  className="inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-text-muted hover:bg-surface-subtle hover:text-text-primary"
                >
                  <AppIcon name="info" size={15} />
                </button>
              </div>
              {theater.area && (
                <p className="mt-0.5 flex items-center gap-1 text-xs font-medium text-text-secondary">
                  <AppIcon name="mapPin" size={12} className="text-crimson" />
                  <span>{theater.area}</span>
                </p>
              )}
            </div>
            <div className="shrink-0 self-start">
              <Badge variant={theater.allowsCancellation ? 'success' : 'neutral'}>
                {theater.allowsCancellation ? 'Cancellation Available' : 'Non-Cancellable'}
              </Badge>
            </div>
          </div>

          <p className="text-xs text-text-secondary">{theater.address}</p>

          <p className="flex flex-wrap items-center gap-1.5 text-xs font-medium text-text-primary">
            <AppIcon name="building" size={13} className="text-text-muted" />
            <span>
              {theater.screenCount} {theater.screenCount === 1 ? 'Screen' : 'Screens'}
              {theater.soundTypes.length > 0 ? ` · ${theater.soundTypes.join(', ')}` : ''}
              {typeof theater.showsTodayCount === 'number' && theater.showsTodayCount > 0
                ? ` · ${theater.showsTodayCount} shows today`
                : ''}
            </span>
          </p>

          <ChipList items={theater.supportedFormats} />
          {facilityLabels.length > 0 && (
            <div className="flex flex-wrap gap-1.5">
              {facilityLabels.slice(0, 4).map((label) => (
                <span
                  key={label}
                  className="rounded-md border border-border bg-surface-subtle px-2 py-0.5 text-[11px] font-medium text-text-secondary"
                >
                  {label}
                </span>
              ))}
            </div>
          )}
        </div>

        <div className="pt-1">
          <Link
            to={`/cinemas/${theater.id}/shows`}
            className="inline-flex min-h-10 w-full items-center justify-center gap-1.5 rounded-xl bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse transition-colors hover:bg-crimson-hover"
          >
            <span>View Shows</span>
            <AppIcon name="chevronRight" size={15} />
          </Link>
        </div>
      </Card>

      <Modal open={infoOpen} onClose={() => setInfoOpen(false)} title={theater.name}>
        <div className="space-y-4 text-sm">
          <div className="flex items-start gap-2.5 rounded-xl bg-surface-subtle p-3">
            <AppIcon name="mapPin" size={16} className="mt-0.5 text-crimson" />
            <div>
              <p className="font-semibold text-text-primary">{theater.area ?? 'Location'}</p>
              <p className="mt-0.5 text-xs text-text-secondary">{theater.address}</p>
            </div>
          </div>

          <div className="grid grid-cols-2 gap-2.5 text-xs">
            <div className="rounded-xl border border-border p-3">
              <p className="font-semibold text-text-primary">M-Ticket &amp; Box Office</p>
              <p className="mt-0.5 text-text-secondary">QR pass or counter pickup</p>
            </div>
            <div className="rounded-xl border border-border p-3">
              <p className="font-semibold text-text-primary">Cancellation Policy</p>
              <p className="mt-0.5 text-text-secondary">
                {theater.allowsCancellation ? 'Allowed up to 2h prior' : 'Non-cancellable venue'}
              </p>
            </div>
          </div>

          {theater.supportedFormats.length > 0 && (
            <div>
              <p className="mb-1.5 text-xs font-semibold text-text-secondary uppercase">
                Supported Formats
              </p>
              <ChipList items={theater.supportedFormats} />
            </div>
          )}
        </div>
      </Modal>
    </>
  )
}
