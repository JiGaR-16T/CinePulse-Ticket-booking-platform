import { useCallback, useEffect, useRef, useState } from 'react'

const SPLASH_SEEN_KEY = 'cinepulse.splash.seen.v3'
const FADE_DURATION_MS = 350
const MAX_SPLASH_MS = 8000

function shouldPlaySplash(): boolean {
  if (typeof window === 'undefined') return false
  if (import.meta.env.MODE === 'test' || window.navigator?.webdriver) return false
  if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return false
  try {
    return window.sessionStorage.getItem(SPLASH_SEEN_KEY) !== '1'
  } catch {
    return true
  }
}

export interface LaunchSplashProps {
  /** Override for tests; defaults to session-based playback check. */
  forcePlay?: boolean
}

/**
 * Full-screen opening splash that plays the bundled CinePulse intro video once per session,
 * maintaining aspect ratio across mobile and desktop viewports and fading smoothly into Home.
 */
export function LaunchSplash({ forcePlay }: LaunchSplashProps = {}) {
  const [visible, setVisible] = useState<boolean>(() => forcePlay ?? shouldPlaySplash())
  const [exiting, setExiting] = useState(false)
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const exitTimerRef = useRef<number | null>(null)

  const finishSplash = useCallback(() => {
    setExiting((alreadyExiting) => {
      if (alreadyExiting) return true
      exitTimerRef.current = window.setTimeout(() => {
        setVisible(false)
      }, FADE_DURATION_MS)
      return true
    })
  }, [])

  useEffect(() => {
    if (!visible) return
    const prevHtmlOverflow = document.documentElement.style.overflow
    const prevBodyOverflow = document.body.style.overflow
    document.documentElement.style.overflow = 'hidden'
    document.body.style.overflow = 'hidden'
    try {
      window.sessionStorage.setItem(SPLASH_SEEN_KEY, '1')
    } catch {
      // Ignore storage quota errors
    }

    const videoEl = videoRef.current
    if (videoEl) {
      videoEl.muted = true
      const playPromise = videoEl.play()
      if (playPromise && typeof playPromise.catch === 'function') {
        playPromise.catch(() => {
          // If autoplay is blocked by the browser/WebView, don't trap the user
          finishSplash()
        })
      }
    }

    const fallbackTimer = window.setTimeout(finishSplash, MAX_SPLASH_MS)

    return () => {
      document.documentElement.style.overflow = prevHtmlOverflow
      document.body.style.overflow = prevBodyOverflow
      window.clearTimeout(fallbackTimer)
      if (exitTimerRef.current !== null) {
        window.clearTimeout(exitTimerRef.current)
        exitTimerRef.current = null
      }
    }
  }, [visible, finishSplash])

  if (!visible) return null

  return (
    <div
      role="status"
      aria-label="Launching CinePulse"
      data-testid="launch-splash"
      className={`fixed inset-0 z-[9999] flex items-center justify-center overflow-hidden bg-[#0A0F1E] px-0 py-0 transition-opacity duration-300 ease-out ${
        exiting ? 'pointer-events-none opacity-0' : 'opacity-100'
      }`}
    >
      {/* Subtle cinematic glow so wide laptop viewports blend seamlessly with the intro video */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_at_center,rgba(244,63,94,0.10)_0%,rgba(10,15,30,0)_60%)]"
      />

      <video
        ref={videoRef}
        src="/cinepulse-splash.mp4"
        autoPlay
        muted
        playsInline
        preload="auto"
        disablePictureInPicture
        aria-hidden="true"
        onEnded={finishSplash}
        onError={finishSplash}
        style={{
          WebkitMaskImage:
            'linear-gradient(to right, transparent 0%, black 12%, black 88%, transparent 100%)',
          maskImage:
            'linear-gradient(to right, transparent 0%, black 12%, black 88%, transparent 100%)',
        }}
        className="relative h-auto max-h-[70dvh] w-full max-w-[420px] object-contain sm:max-h-[92dvh] sm:max-w-[560px] md:max-h-[98dvh] md:max-w-[720px] lg:max-h-[100dvh] lg:max-w-[840px]"
      />

      <button
        type="button"
        onClick={finishSplash}
        className="safe-bottom absolute right-5 bottom-6 z-[10000] rounded-full border border-white/15 bg-white/10 px-4 py-2 font-mono text-[11px] tracking-[0.14em] text-white/75 backdrop-blur-sm transition-colors hover:bg-white/20 hover:text-white"
      >
        SKIP INTRO
      </button>
    </div>
  )
}

export default LaunchSplash
