import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useToast } from '../../app/toast-context'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Skeleton } from '../../components/ui/Skeleton'
import { cn } from '../../lib/classNames'
import { getMovieStoryline } from '../../data/movieDescriptions'
import { formatDuration } from '../../lib/format'
import { useWatchlist } from '../../lib/watchlist'
import type { MovieCardDto } from '../../types'
import { PosterImage } from './PosterImage'
import { QuickViewModal } from './QuickViewModal'
import { RatingBadge } from './RatingBadge'
import { TrailerButton } from './TrailerButton'

export interface MovieCardProps {
  movie: MovieCardDto
  cityName?: string | null
  className?: string
}

export function MovieCard({ movie, cityName, className }: MovieCardProps) {
  const { isSaved, toggle } = useWatchlist()
  const { showToast } = useToast()
  const [quickViewOpen, setQuickViewOpen] = useState(false)

  const saved = isSaved(movie.id)
  const storyline = getMovieStoryline(movie.title, movie.description)
  const statusLabel =
    movie.derivedStatus === 'NO_UPCOMING_SHOWS'
      ? cityName
        ? `No upcoming shows in ${cityName}`
        : 'No upcoming shows'
      : movie.derivedStatus === 'COMING_SOON'
        ? 'Coming Soon'
        : null

  const handleToggleWatchlist = () => {
    const added = toggle(movie.id)
    showToast({
      title: added ? `Saved "${movie.title}" to Watchlist` : `Removed "${movie.title}" from Watchlist`,
      variant: 'info',
    })
  }

  return (
    <>
      <article
        className={cn(
          'group relative flex flex-col overflow-hidden rounded-2xl border border-border bg-surface shadow-[var(--shadow-card)] transition-all duration-200 hover:-translate-y-0.5 hover:border-crimson/40 hover:shadow-[var(--shadow-elevated)]',
          className,
        )}
      >
        <div className="relative overflow-hidden">
          <Link
            to={`/movies/${movie.id}`}
            aria-hidden="true"
            tabIndex={-1}
            className="block focus-visible:outline-none"
          >
            <PosterImage
              src={movie.posterUrl}
              title={movie.title}
              alt={`${movie.title} poster`}
              aspect="poster"
              isDemo={movie.metadataSource === 'DEMO'}
              className="transition-transform duration-300 group-hover:scale-[1.04]"
            />

            {movie.backdropUrl && (
              <img
                src={movie.backdropUrl}
                alt=""
                aria-hidden="true"
                loading="lazy"
                className="pointer-events-none absolute inset-0 h-full w-full object-cover opacity-0 transition-opacity duration-300 group-hover:opacity-100"
              />
            )}

            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-x-0 bottom-0 h-20 bg-gradient-to-t from-black/80 via-black/30 to-transparent opacity-0 transition-opacity duration-200 group-hover:opacity-100"
            />
          </Link>

          {movie.certification && (
            <span className="pointer-events-none absolute top-2 left-2 rounded-md bg-slate-subnav/90 px-2 py-0.5 text-[10px] font-bold text-text-inverse backdrop-blur-xs">
              {movie.certification}
            </span>
          )}

          <div className="absolute right-2 bottom-10 z-10 flex items-center gap-1.5 opacity-95 transition-opacity duration-200 sm:opacity-0 sm:group-focus-within:opacity-100 sm:group-hover:opacity-100">
            <button
              type="button"
              onClick={handleToggleWatchlist}
              aria-label={saved ? `Remove ${movie.title} from watchlist` : `Save ${movie.title} to watchlist`}
              aria-pressed={saved}
              className={cn(
                'inline-flex h-8 w-8 items-center justify-center rounded-full border backdrop-blur-md transition-colors',
                saved
                  ? 'border-crimson bg-crimson text-text-inverse'
                  : 'border-white/25 bg-slate-header/80 text-text-inverse hover:bg-slate-header',
              )}
            >
              <AppIcon name="bookmark" size={14} />
            </button>
            <button
              type="button"
              onClick={() => setQuickViewOpen(true)}
              aria-label={`Quick view ${movie.title}`}
              className="inline-flex h-8 items-center gap-1 rounded-full border border-white/25 bg-slate-header/80 px-2.5 text-[11px] font-semibold text-text-inverse backdrop-blur-md transition-colors hover:bg-slate-header"
            >
              <AppIcon name="eye" size={13} />
              <span className="hidden sm:inline">Quick View</span>
            </button>
          </div>

          <RatingBadge
            rating={movie.rating}
            votesCount={movie.votesCount}
            variant="bar"
            className="rounded-none"
          />
        </div>

        <Link
          to={`/movies/${movie.id}`}
          className="flex flex-1 flex-col justify-between gap-2 p-3 focus-visible:outline-none"
        >
          <div>
            <h3 className="font-display line-clamp-2 text-sm font-bold text-text-primary group-hover:text-crimson">
              {movie.title}
            </h3>
            <p className="mt-1 line-clamp-1 text-xs text-text-secondary">
              {movie.genres.length > 0 ? movie.genres.join(' · ') : formatDuration(movie.durationMinutes)}
            </p>
            {storyline && (
              <p className="mt-1.5 line-clamp-2 text-[11px] leading-snug text-text-muted">
                {storyline}
              </p>
            )}
          </div>

          <div className="space-y-1.5">
            {movie.languages.length > 0 && (
              <p className="line-clamp-1 text-[11px] font-medium text-text-muted">
                {movie.languages.join(', ')}
              </p>
            )}
            <div className="flex flex-wrap gap-1">
              {movie.formats.slice(0, 3).map((fmt) => (
                <Badge key={fmt} variant="neutral">
                  {fmt}
                </Badge>
              ))}
              {statusLabel && (
                <Badge variant={movie.derivedStatus === 'COMING_SOON' ? 'warning' : 'neutral'}>
                  {statusLabel}
                </Badge>
              )}
            </div>
          </div>
        </Link>

        <div className="border-t border-border px-3 py-2">
          <TrailerButton
            movieTitle={movie.title}
            trailerWatchUrl={movie.trailerWatchUrl}
            trailerSearchUrl={movie.trailerSearchUrl}
            size="sm"
            variant="ghost"
            className="w-full justify-start px-1.5"
          />
        </div>
      </article>

      <QuickViewModal
        movie={movie}
        open={quickViewOpen}
        onClose={() => setQuickViewOpen(false)}
        cityName={cityName}
        saved={saved}
        onToggleWatchlist={handleToggleWatchlist}
      />
    </>
  )
}

export function MovieCardSkeleton() {
  return (
    <div className="overflow-hidden rounded-2xl border border-border bg-surface">
      <Skeleton className="aspect-[2/3] w-full rounded-none" />
      <div className="space-y-2 p-3">
        <Skeleton className="h-4 w-3/4" />
        <Skeleton className="h-3 w-1/2" />
        <div className="flex gap-1.5 pt-1">
          <Skeleton className="h-5 w-10 rounded-full" />
          <Skeleton className="h-5 w-12 rounded-full" />
        </div>
      </div>
    </div>
  )
}
