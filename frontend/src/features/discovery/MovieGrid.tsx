import { cn } from '../../lib/classNames'
import type { MovieCardDto } from '../../types'
import { MovieCard, MovieCardSkeleton } from './MovieCard'

export interface MovieGridProps {
  movies: readonly MovieCardDto[]
  cityName?: string | null
  columns?: 'home' | 'catalog'
  className?: string
}

export function MovieGrid({
  movies,
  cityName,
  columns = 'catalog',
  className,
}: MovieGridProps) {
  const gridCols =
    columns === 'home'
      ? 'grid-cols-2 md:grid-cols-3 xl:grid-cols-4'
      : 'grid-cols-2 md:grid-cols-3'

  return (
    <div className={cn('grid gap-4', gridCols, className)}>
      {movies.map((movie) => (
        <MovieCard key={movie.id} movie={movie} cityName={cityName} />
      ))}
    </div>
  )
}

export function MovieGridSkeleton({
  count = 8,
  columns = 'catalog',
  className,
}: {
  count?: number
  columns?: 'home' | 'catalog'
  className?: string
}) {
  const gridCols =
    columns === 'home'
      ? 'grid-cols-2 md:grid-cols-3 xl:grid-cols-4'
      : 'grid-cols-2 md:grid-cols-3'

  return (
    <div className={cn('grid gap-4', gridCols, className)}>
      {Array.from({ length: count }).map((_, idx) => (
        <MovieCardSkeleton key={idx} />
      ))}
    </div>
  )
}
