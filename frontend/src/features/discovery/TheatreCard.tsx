import { Link } from 'react-router-dom'
import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import type { TheaterSummaryDto } from '../../types'
import { ChipList } from './ChipList'

export interface TheatreCardProps {
  theater: TheaterSummaryDto
}

export function TheatreCard({ theater }: TheatreCardProps) {
  return (
    <Card className="flex flex-col justify-between gap-4">
      <div className="space-y-2">
        <div className="flex items-start justify-between gap-2">
          <div>
            <h3 className="text-base font-bold text-text-primary">{theater.name}</h3>
            {theater.area && (
              <p className="text-xs font-medium text-text-secondary">{theater.area}</p>
            )}
          </div>
          <Badge variant={theater.allowsCancellation ? 'success' : 'neutral'}>
            {theater.allowsCancellation ? 'Cancellation Available' : 'Non-Cancellable'}
          </Badge>
        </div>

        <p className="text-xs text-text-secondary">{theater.address}</p>

        <p className="text-xs font-medium text-text-primary">
          {theater.screenCount} {theater.screenCount === 1 ? 'Screen' : 'Screens'}
          {theater.soundTypes.length > 0 ? ` · ${theater.soundTypes.join(', ')}` : ''}
        </p>

        <ChipList items={theater.supportedFormats} />
      </div>

      <div className="pt-1">
        <Link
          to={`/cinemas/${theater.id}/shows`}
          className="inline-flex min-h-10 w-full items-center justify-center rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
        >
          View Shows
        </Link>
      </div>
    </Card>
  )
}
