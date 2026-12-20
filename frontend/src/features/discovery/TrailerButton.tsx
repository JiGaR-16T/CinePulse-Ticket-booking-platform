import { useState } from 'react'
import { AppIcon } from '../../components/ui/AppIcon'
import { cn } from '../../lib/classNames'
import { TrailerModal } from './TrailerModal'

const YOUTUBE_ID_PATTERN = /^[A-Za-z0-9_-]{11}$/

function extractNormalizedYouTubeWatchUrl(raw: string | null | undefined): string | null {
  if (!raw) return null
  const trimmed = raw.trim()
  if (!trimmed) return null
  if (YOUTUBE_ID_PATTERN.test(trimmed)) {
    return `https://www.youtube.com/watch?v=${trimmed}`
  }
  try {
    const url = new URL(trimmed)
    const host = url.hostname.toLowerCase()
    let id: string | null = null
    if (host === 'youtu.be' || host === 'www.youtu.be') {
      id = url.pathname.replace(/^\/+/, '').split('/')[0] ?? null
    } else if (host.endsWith('youtube.com') || host.endsWith('youtube-nocookie.com')) {
      if (url.pathname === '/watch') {
        id = url.searchParams.get('v')
      } else {
        const match = /^\/(?:embed|shorts|v)\/([A-Za-z0-9_-]{11})/.exec(url.pathname)
        id = match?.[1] ?? null
      }
    }
    if (id && YOUTUBE_ID_PATTERN.test(id)) {
      return `https://www.youtube.com/watch?v=${id}`
    }
  } catch {
    return null
  }
  return null
}

function buildYouTubeSearchUrl(movieTitle: string): string {
  const query = `${movieTitle.trim()} official trailer`.trim()
  return `https://www.youtube.com/results?search_query=${encodeURIComponent(query)}`
}

export interface TrailerButtonProps {
  movieTitle: string
  trailerUrl?: string | null
  trailerWatchUrl?: string | null
  trailerSearchUrl?: string | null
  size?: 'sm' | 'md'
  variant?: 'secondary' | 'ghost'
  className?: string
  onClick?: (e: React.MouseEvent<HTMLElement>) => void
  onModalOpenChange?: (open: boolean) => void
}

/**
 * Shared TrailerButton:
 * - When a validated YouTube trailer URL exists, opens the in-app TrailerModal
 *   so the trailer plays directly inside CinePulse instead of leaving the app.
 * - Falls back cleanly to a YouTube search URL ("Search Trailer on YouTube") when no valid ID exists.
 */
export function TrailerButton({
  movieTitle,
  trailerUrl,
  trailerWatchUrl,
  trailerSearchUrl,
  size = 'md',
  variant = 'secondary',
  className,
  onClick,
  onModalOpenChange,
}: TrailerButtonProps) {
  const [activeTrailer, setActiveTrailer] = useState<{ title: string; url: string } | null>(null)
  const modalOpen = activeTrailer !== null
  const normalizedWatch =
    trailerWatchUrl && extractNormalizedYouTubeWatchUrl(trailerWatchUrl)
      ? trailerWatchUrl
      : extractNormalizedYouTubeWatchUrl(trailerUrl)
  const fallbackSearch = trailerSearchUrl || buildYouTubeSearchUrl(movieTitle)

  const sharedClass = cn(
    'inline-flex items-center justify-center gap-1.5 rounded-xl font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-crimson',
    size === 'sm' ? 'h-8 px-3 text-xs' : 'h-10 px-4 text-sm',
    variant === 'secondary'
      ? 'border border-border bg-surface text-text-primary hover:bg-surface-subtle'
      : 'text-text-secondary hover:bg-surface-subtle hover:text-text-primary',
    className,
  )

  if (normalizedWatch) {
    return (
      <>
        <button
          type="button"
          onClick={(e) => {
            onClick?.(e)
            setActiveTrailer({ title: movieTitle, url: normalizedWatch })
            onModalOpenChange?.(true)
          }}
          className={sharedClass}
        >
          <AppIcon name="play" size={size === 'sm' ? 13 : 15} />
          <span>Watch Trailer</span>
        </button>
        <TrailerModal
          open={modalOpen}
          onClose={() => {
            setActiveTrailer(null)
            onModalOpenChange?.(false)
          }}
          movieTitle={activeTrailer?.title ?? movieTitle}
          trailerUrl={activeTrailer?.url ?? normalizedWatch}
        />
      </>
    )
  }

  return (
    <a
      href={fallbackSearch}
      target="_blank"
      rel="noopener noreferrer"
      onClick={onClick}
      className={sharedClass}
    >
      <AppIcon name="play" size={size === 'sm' ? 13 : 15} />
      <span>Search Trailer on YouTube</span>
    </a>
  )
}
