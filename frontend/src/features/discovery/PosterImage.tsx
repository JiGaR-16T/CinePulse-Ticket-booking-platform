import { useState } from 'react'
import { cn } from '../../lib/classNames'

export interface PosterImageProps {
  src?: string | null
  title: string
  alt?: string
  aspect?: 'poster' | 'square' | 'avatar'
  className?: string
}

function getInitials(title: string): string {
  const words = title.trim().split(/\s+/).filter(Boolean)
  if (words.length === 0) return 'CP'
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase()
  return `${words[0][0]}${words[1][0]}`.toUpperCase()
}

export function PosterImage({
  src,
  title,
  alt,
  aspect = 'poster',
  className,
}: PosterImageProps) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null)
  const cleanSrc = src?.trim() || null
  const showFallback = !cleanSrc || failedSrc === cleanSrc

  const aspectClass =
    aspect === 'poster'
      ? 'aspect-[2/3]'
      : aspect === 'square'
        ? 'aspect-square'
        : 'aspect-square rounded-full'

  return (
    <div
      className={cn(
        'relative overflow-hidden bg-slate-header text-text-inverse',
        aspectClass,
        className,
      )}
    >
      {showFallback ? (
        <div
          role="img"
          aria-label={alt ?? title}
          className="flex h-full w-full flex-col items-center justify-center bg-gradient-to-br from-slate-header via-slate-subnav to-crimson/80 p-3 text-center"
        >
          <span className="text-xl font-extrabold tracking-wider text-text-inverse">
            {getInitials(title)}
          </span>
          {aspect === 'poster' && (
            <span className="mt-1 line-clamp-2 text-[11px] font-medium text-text-inverse/80">
              {title}
            </span>
          )}
        </div>
      ) : (
        <img
          src={cleanSrc}
          alt={alt ?? `${title} poster`}
          loading="lazy"
          onError={() => setFailedSrc(cleanSrc)}
          className="h-full w-full object-cover"
        />
      )}
    </div>
  )
}
