import { Link } from 'react-router-dom'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Modal } from '../../components/ui/Modal'
import { getMovieStoryline } from '../../data/movieDescriptions'
import { formatDuration } from '../../lib/format'
import type { MovieCardDto } from '../../types'
import { PosterImage } from './PosterImage'
import { RatingBadge } from './RatingBadge'

export interface QuickViewModalProps {
  movie: MovieCardDto | null
  open: boolean
  onClose: () => void
  cityName?: string | null
  saved?: boolean
  onToggleWatchlist?: () => void
}

export function QuickViewModal({
  movie,
  open,
  onClose,
  cityName,
  saved = false,
  onToggleWatchlist,
}: QuickViewModalProps) {
  if (!movie) return null
  const storyline = getMovieStoryline(movie.title, movie.description)

  const statusText =
    movie.derivedStatus === 'NOW_SHOWING'
      ? cityName
        ? `Now Showing in ${cityName}`
        : 'Now Showing'
      : movie.derivedStatus === 'COMING_SOON'
        ? 'Coming Soon'
        : 'No Upcoming Shows'

  return (
    <Modal open={open} onClose={onClose} title={movie.title} size="lg">
      <div className="flex flex-col gap-5 sm:flex-row">
        <div className="mx-auto w-40 shrink-0 sm:mx-0">
          <PosterImage
            src={movie.posterUrl}
            title={movie.title}
            aspect="poster"
            isDemo={movie.metadataSource === 'DEMO'}
            className="rounded-xl shadow-md"
          />
        </div>

        <div className="flex flex-1 flex-col justify-between gap-4">
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <Badge variant={movie.derivedStatus === 'COMING_SOON' ? 'warning' : 'crimson'}>
                {statusText}
              </Badge>
              {movie.certification && <Badge variant="neutral">{movie.certification}</Badge>}
              {movie.metadataSource === 'DEMO' && <Badge variant="info">Demo Title</Badge>}
            </div>

            <div className="flex flex-wrap items-center gap-3">
              <RatingBadge rating={movie.rating} votesCount={movie.votesCount} />
              <span className="text-xs font-medium text-text-secondary">
                {formatDuration(movie.durationMinutes)}
              </span>
              <span className="text-xs text-text-muted">Release: {movie.releaseDate}</span>
            </div>

            {movie.genres.length > 0 && (
              <div className="flex flex-wrap gap-1.5">
                {movie.genres.map((genre) => (
                  <Badge key={genre} variant="neutral">
                    {genre}
                  </Badge>
                ))}
              </div>
            )}

            {storyline && (
              <p className="line-clamp-4 text-xs leading-relaxed text-text-secondary">
                {storyline}
              </p>
            )}

            <div className="space-y-1 text-xs text-text-secondary">
              {movie.languages.length > 0 && (
                <p>
                  <span className="font-semibold text-text-primary">Languages:</span>{' '}
                  {movie.languages.join(', ')}
                </p>
              )}
              {movie.formats.length > 0 && (
                <p>
                  <span className="font-semibold text-text-primary">Formats:</span>{' '}
                  {movie.formats.join(', ')}
                </p>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5 pt-2">
            <Link
              to={`/movies/${movie.id}`}
              onClick={onClose}
              className="inline-flex min-h-10 items-center gap-1.5 rounded-xl bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              <span>{movie.derivedStatus === 'NOW_SHOWING' ? 'Book Tickets' : 'View Details'}</span>
              <AppIcon name="arrowRight" size={14} />
            </Link>
            {onToggleWatchlist && (
              <Button type="button" variant="secondary" size="md" onClick={onToggleWatchlist}>
                <AppIcon name="bookmark" size={14} />
                <span>{saved ? 'In Watchlist' : 'Watchlist'}</span>
              </Button>
            )}
          </div>
        </div>
      </div>
    </Modal>
  )
}
