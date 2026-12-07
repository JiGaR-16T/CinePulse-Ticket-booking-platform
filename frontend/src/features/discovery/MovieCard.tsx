import { Link } from 'react-router-dom'
import { Badge } from '../../components/ui/Badge'
import { Skeleton } from '../../components/ui/Skeleton'
import { cn } from '../../lib/classNames'
import { formatDuration } from '../../lib/format'
import type { MovieCardDto } from '../../types'
import { PosterImage } from './PosterImage'
import { RatingBadge } from './RatingBadge'

export interface MovieCardProps {
  movie: MovieCardDto
  cityName?: string | null
  className?: string
}

export function MovieCard({ movie, cityName, className }: MovieCardProps) {
  const statusLabel =
    movie.derivedStatus === 'NO_UPCOMING_SHOWS'
      ? cityName
        ? `No upcoming shows in ${cityName}`
        : 'No upcoming shows'
      : movie.derivedStatus === 'COMING_SOON'
        ? 'Coming Soon'
        : null

  return (
    <article
      className={cn(
        'group flex flex-col overflow-hidden rounded-2xl border border-border bg-surface shadow-[var(--shadow-card)] transition-all duration-200 hover:-translate-y-0.5 hover:shadow-[var(--shadow-elevated)]',
        className,
      )}
    >
      <Link
        to={`/movies/${movie.id}`}
        className="flex flex-1 flex-col focus-visible:outline-none"
      >
        <div className="relative overflow-hidden">
          <PosterImage
            src={movie.posterUrl}
            title={movie.title}
            alt={`${movie.title} poster`}
            aspect="poster"
            className="transition-transform duration-300 group-hover:scale-[1.03]"
          />
          {movie.certification && (
            <span className="absolute top-2 left-2 rounded bg-slate-subnav/90 px-2 py-0.5 text-[11px] font-bold text-text-inverse">
              {movie.certification}
            </span>
          )}
          <RatingBadge
            rating={movie.rating}
            votesCount={movie.votesCount}
            variant="bar"
            className="rounded-none"
          />
        </div>

        <div className="flex flex-1 flex-col justify-between gap-2 p-3">
          <div>
            <h3 className="line-clamp-2 text-sm font-bold text-text-primary group-hover:text-crimson">
              {movie.title}
            </h3>
            <p className="mt-1 text-xs text-text-secondary">
              {formatDuration(movie.durationMinutes)}
              {movie.genres.length > 0 ? ` · ${movie.genres.slice(0, 2).join(', ')}` : ''}
            </p>
            {movie.languages.length > 0 && (
              <p className="mt-0.5 truncate text-xs text-text-muted">
                {movie.languages.join(', ')}
                {movie.formats.length > 0 ? ` · ${movie.formats.join('/')}` : ''}
              </p>
            )}
          </div>

          {statusLabel && (
            <Badge
              variant={movie.derivedStatus === 'COMING_SOON' ? 'warning' : 'neutral'}
              className="w-fit"
            >
              {statusLabel}
            </Badge>
          )}
        </div>
      </Link>
    </article>
  )
}

export function MovieCardSkeleton() {
  return (
    <div
      aria-hidden="true"
      className="flex flex-col overflow-hidden rounded-xl border border-border bg-surface"
    >
      <Skeleton className="aspect-[2/3] w-full rounded-none" />
      <div className="space-y-2 p-3">
        <Skeleton className="h-4 w-4/5" />
        <Skeleton className="h-3 w-3/5" />
        <Skeleton className="h-3 w-2/3" />
      </div>
    </div>
  )
}
