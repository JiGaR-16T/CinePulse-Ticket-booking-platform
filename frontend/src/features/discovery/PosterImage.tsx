import { useState } from 'react'
import { cn } from '../../lib/classNames'

export interface PosterImageProps {
  src?: string | null
  title: string
  alt?: string
  aspect?: 'poster' | 'square' | 'avatar'
  sizes?: string
  isDemo?: boolean
  className?: string
}

const TMDB_SIZE_REGEX = /^(https:\/\/image\.tmdb\.org\/t\/p\/)(w\d+|original)(\/.+)$/i

function getInitials(title: string): string {
  const words = title.trim().split(/\s+/).filter(Boolean)
  if (words.length === 0) return 'CP'
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase()
  return `${words[0][0]}${words[1][0]}`.toUpperCase()
}

function buildTmdbSrcSet(url: string): string | undefined {
  const match = TMDB_SIZE_REGEX.exec(url)
  if (!match) return undefined
  const [, prefix, , path] = match
  return `${prefix}w342${path} 342w, ${prefix}w500${path} 500w, ${prefix}w780${path} 780w`
}

export function PosterImage({
  src,
  title,
  alt,
  aspect = 'poster',
  sizes = '(max-width: 640px) 46vw, (max-width: 1024px) 24vw, 220px',
  isDemo = false,
  className,
}: PosterImageProps) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null)
  const [loadedSrc, setLoadedSrc] = useState<string | null>(null)

  const cleanSrc = src?.trim() || null
  const showFallback = !cleanSrc || failedSrc === cleanSrc
  const isLoaded = !showFallback && loadedSrc === cleanSrc
  const srcSet = !showFallback && cleanSrc ? buildTmdbSrcSet(cleanSrc) : undefined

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
          <span className="font-display text-xl font-extrabold tracking-wider text-text-inverse">
            {getInitials(title)}
          </span>
          {aspect === 'poster' && (
            <span className="mt-1 line-clamp-2 text-[11px] font-medium text-text-inverse/85">
              {title}
            </span>
          )}
        </div>
      ) : (
        <>
          {!isLoaded && (
            <div
              aria-hidden="true"
              className="absolute inset-0 animate-pulse bg-surface-subtle"
            />
          )}
          <img
            src={cleanSrc}
            srcSet={srcSet}
            sizes={srcSet ? sizes : undefined}
            alt={alt ?? `${title} poster`}
            loading="lazy"
            decoding="async"
            onLoad={() => setLoadedSrc(cleanSrc)}
            onError={() => setFailedSrc(cleanSrc)}
            className={cn(
              'h-full w-full object-cover transition-opacity duration-300',
              isLoaded ? 'opacity-100' : 'opacity-0',
            )}
          />
        </>
      )}

      {isDemo && aspect === 'poster' && (
        <span className="pointer-events-none absolute top-2 right-2 rounded-full bg-slate-header/85 px-2 py-0.5 text-[10px] font-semibold tracking-wide text-text-inverse uppercase backdrop-blur-xs">
          Demo
        </span>
      )}
    </div>
  )
}
