import { useEffect, useState } from 'react'
import { cn } from '../../lib/classNames'

const SPLASH_SEEN_KEY = 'cinepulse.splash.seen'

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

/**
 * BookMyShow-inspired cinematic launch splash played once per browser/app session
 * on initial open, revealing the CinePulse app with a smooth curtain fade.
 */
export function LaunchSplash() {
  const [visible, setVisible] = useState<boolean>(() => shouldPlaySplash())
  const [exiting, setExiting] = useState(false)

  useEffect(() => {
    if (!visible) return
    try {
      window.sessionStorage.setItem(SPLASH_SEEN_KEY, '1')
    } catch {
      // Ignore storage quota errors
    }

    const exitTimer = window.setTimeout(() => setExiting(true), 1250)
    const hideTimer = window.setTimeout(() => setVisible(false), 1650)
    return () => {
      window.clearTimeout(exitTimer)
      window.clearTimeout(hideTimer)
    }
  }, [visible])

  if (!visible) return null

  const handleSkip = () => {
    setExiting(true)
    window.setTimeout(() => setVisible(false), 260)
  }

  return (
    <div
      role="status"
      aria-label="Launching CinePulse"
      className={cn(
        'fixed inset-0 z-[100] flex flex-col items-center justify-center overflow-hidden bg-slate-header text-text-inverse transition-all duration-400',
        exiting ? 'pointer-events-none opacity-0 scale-[1.03]' : 'opacity-100 scale-100',
      )}
    >
      {/* Radial crimson cinema spotlight */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute h-[420px] w-[420px] rounded-full bg-crimson/25 blur-3xl"
      />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-gradient-to-b from-black/30 via-transparent to-black/60"
      />

      <div className="relative z-10 flex flex-col items-center gap-5 px-6 text-center">
        {/* Animated perforated ticket emblem */}
        <div className="animate-cp-splash-pop relative flex h-20 w-24 items-center justify-center rounded-2xl bg-gradient-to-br from-crimson to-crimson-hover shadow-[0_18px_50px_-10px_rgba(248,68,100,0.65)] ring-1 ring-white/25">
          <span
            aria-hidden="true"
            className="absolute -left-2 h-4 w-4 rounded-full bg-slate-header"
          />
          <span
            aria-hidden="true"
            className="absolute -right-2 h-4 w-4 rounded-full bg-slate-header"
          />
          <span className="font-display text-3xl font-black tracking-tight text-white">
            CP
          </span>
        </div>

        {/* CinePulse wordmark reveal */}
        <div className="animate-cp-splash-wordmark space-y-1.5">
          <h1 className="font-display text-4xl font-extrabold tracking-tight text-white sm:text-5xl">
            Cine<span className="text-crimson">Pulse</span>
          </h1>
          <p className="text-xs font-medium tracking-[0.22em] text-white/70 uppercase">
            Movies · Cinemas · Experiences
          </p>
        </div>

        {/* Sleek crimson progress pulse */}
        <div className="mt-2 h-1 w-44 overflow-hidden rounded-full bg-white/15">
          <div className="animate-cp-splash-bar h-full w-full rounded-full bg-gradient-to-r from-crimson to-pink-400" />
        </div>
      </div>

      <button
        type="button"
        onClick={handleSkip}
        className="absolute right-5 bottom-6 rounded-full border border-white/20 bg-white/10 px-3.5 py-1.5 text-xs font-medium text-white/80 backdrop-blur-sm transition hover:bg-white/20 hover:text-white"
      >
        Skip ›
      </button>
    </div>
  )
}

export default LaunchSplash
