import { cn } from '../../lib/classNames'

export function TmdbAttribution({ className }: { className?: string }) {
  return (
    <p className={cn('text-[11px] text-text-muted', className)}>
      Movie posters &amp; metadata powered by{' '}
      <a
        href="https://www.themoviedb.org"
        target="_blank"
        rel="noopener noreferrer"
        className="underline hover:text-crimson"
      >
        TMDB
      </a>
      . This product uses the TMDB API but is not endorsed or certified by TMDB.
    </p>
  )
}
