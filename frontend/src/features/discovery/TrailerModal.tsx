import { useEffect, useState } from 'react'
import { Modal } from '../../components/ui/Modal'

function extractYouTubeVideoId(url: string | null | undefined): string | null {
  if (!url) return null
  try {
    const parsed = new URL(url.trim())
    const host = parsed.hostname.toLowerCase()
    if (host.includes('youtu.be')) {
      const id = parsed.pathname.replace(/^\//, '').split('/')[0]
      return /^[A-Za-z0-9_-]{6,20}$/.test(id) ? id : null
    }
    if (host.includes('youtube.com') || host.includes('youtube-nocookie.com')) {
      const v = parsed.searchParams.get('v')
      if (v && /^[A-Za-z0-9_-]{6,20}$/.test(v)) return v
      const parts = parsed.pathname.split('/').filter(Boolean)
      const embedIdx = parts.findIndex((p) => p === 'embed' || p === 'shorts')
      if (embedIdx >= 0 && parts[embedIdx + 1] && /^[A-Za-z0-9_-]{6,20}$/.test(parts[embedIdx + 1])) {
        return parts[embedIdx + 1]
      }
    }
  } catch {
    if (/^[A-Za-z0-9_-]{6,20}$/.test(url.trim())) return url.trim()
  }
  return null
}

export interface TrailerModalProps {
  open: boolean
  onClose: () => void
  movieTitle: string
  trailerUrl: string | null | undefined
}

/**
 * Privacy-friendly YouTube trailer modal (`youtube-nocookie.com`) that lazy-loads
 * the iframe only when opened and unmounts cleanly on close to stop playback.
 */
export function TrailerModal({ open, onClose, movieTitle, trailerUrl }: TrailerModalProps) {
  const [embedFailed, setEmbedFailed] = useState(false)
  const videoId = extractYouTubeVideoId(trailerUrl)
  const embedSrc = videoId
    ? `https://www.youtube-nocookie.com/embed/${videoId}?autoplay=1&rel=0`
    : null

  useEffect(() => {
    if (!open) return
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', handleKey)
    return () => window.removeEventListener('keydown', handleKey)
  }, [open, onClose])

  return (
    <Modal open={open} onClose={onClose} title={`${movieTitle} — Official Trailer`}>
      {!open ? null : embedSrc && !embedFailed ? (
        <div className="space-y-3">
          <div className="relative aspect-video w-full overflow-hidden rounded-xl bg-black">
            <iframe
              src={embedSrc}
              title={`${movieTitle} trailer`}
              allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture"
              allowFullScreen
              className="h-full w-full border-0"
              onError={() => setEmbedFailed(true)}
            />
          </div>
          {trailerUrl && (
            <div className="flex justify-end">
              <a
                href={trailerUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="text-xs font-semibold text-crimson hover:underline"
              >
                Open on YouTube ↗
              </a>
            </div>
          )}
        </div>
      ) : (
        <div className="space-y-3 rounded-xl border border-border bg-surface-subtle p-4 text-center">
          <p className="text-sm font-medium text-text-primary">
            Trailer preview could not be embedded in this view.
          </p>
          {trailerUrl && (
            <a
              href={trailerUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center rounded-xl bg-crimson px-4 py-2 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Watch Trailer on YouTube ↗
            </a>
          )}
        </div>
      )}
    </Modal>
  )
}
