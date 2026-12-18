import { useEffect, useId, useState } from 'react'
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
 * Cinematic launch splash played once per browser/app session on initial open,
 * featuring the official CinePulse ticket & pulse logo with projector beams,
 * pulse sonar rings, and a smooth curtain reveal.
 */
export function LaunchSplash() {
  const [visible, setVisible] = useState<boolean>(() => shouldPlaySplash())
  const [exiting, setExiting] = useState(false)
  const uid = useId().replace(/:/g, '')
  const gradId = `cp-splash-ticket-grad-${uid}`
  const glowId = `cp-splash-pulse-glow-${uid}`

  useEffect(() => {
    if (!visible) return
    try {
      window.sessionStorage.setItem(SPLASH_SEEN_KEY, '1')
    } catch {
      // Ignore storage quota errors
    }

    const exitTimer = window.setTimeout(() => setExiting(true), 1900)
    const hideTimer = window.setTimeout(() => setVisible(false), 2350)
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
        'fixed inset-0 z-[100] flex flex-col items-center justify-center overflow-hidden bg-[#07080f] text-white transition-all duration-500',
        exiting ? 'pointer-events-none opacity-0 scale-[1.04] blur-sm' : 'opacity-100 scale-100 blur-0',
      )}
    >
      {/* Dual cinema projector light beams */}
      <div
        aria-hidden="true"
        className="animate-cp-splash-beam pointer-events-none absolute -top-32 left-1/2 h-[540px] w-[260px] -translate-x-1/2 bg-gradient-to-b from-[#ff3f5c]/25 via-[#ff6a54]/10 to-transparent blur-3xl"
      />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute h-[460px] w-[460px] rounded-full bg-[radial-gradient(circle,rgba(255,63,92,0.28)_0%,rgba(217,39,88,0.1)_42%,transparent_72%)] blur-2xl"
      />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-[radial-gradient(circle_at_center,transparent_35%,rgba(4,5,10,0.88)_100%)]"
      />

      <div className="relative z-10 flex flex-col items-center gap-6 px-6 text-center">
        {/* Official CinePulse ticket & heartbeat SVG logo with sonar rings + orbiting halo */}
        <div className="relative flex h-36 w-44 items-center justify-center">
          {/* Expanding pulse sonar rings */}
          <span
            aria-hidden="true"
            className="animate-cp-splash-ring pointer-events-none absolute h-28 w-28 rounded-full border border-[#ff405e]/45"
          />
          <span
            aria-hidden="true"
            style={{ animationDelay: '750ms' }}
            className="animate-cp-splash-ring pointer-events-none absolute h-28 w-28 rounded-full border border-[#ff6a54]/30"
          />

          {/* Subtle orbiting conic halo */}
          <div
            aria-hidden="true"
            className="animate-cp-splash-orbit pointer-events-none absolute h-32 w-32 rounded-full bg-[conic-gradient(from_0deg,transparent_0deg,rgba(255,64,94,0.45)_75deg,rgba(255,106,84,0.2)_140deg,transparent_220deg)] p-[1px] opacity-70 blur-[1px]"
          />

          {/* 3D Animated CinePulse Logo */}
          <div className="animate-cp-splash-pop relative overflow-hidden rounded-2xl p-2">
            {/* Diagonal glossy light sheen */}
            <span
              aria-hidden="true"
              className="animate-cp-splash-sheen pointer-events-none absolute inset-y-0 left-0 z-20 w-10 bg-gradient-to-r from-transparent via-white/40 to-transparent"
            />
            <svg
              width={132}
              height={102}
              viewBox="0 0 44 34"
              fill="none"
              aria-hidden="true"
              className="relative z-10 drop-shadow-[0_12px_28px_rgba(255,63,92,0.55)]"
            >
              <defs>
                <linearGradient id={gradId} x1="2" y1="4" x2="42" y2="30" gradientUnits="userSpaceOnUse">
                  <stop offset="0%" stopColor="#d92758" />
                  <stop offset="55%" stopColor="#ff3f5c" />
                  <stop offset="100%" stopColor="#ff6a54" />
                </linearGradient>
                <filter id={glowId} x="-25%" y="-30%" width="150%" height="160%">
                  <feGaussianBlur stdDeviation="1.3" result="blur" />
                  <feMerge>
                    <feMergeNode in="blur" />
                    <feMergeNode in="SourceGraphic" />
                  </feMerge>
                </filter>
              </defs>

              {/* Cinema ticket body with side notches */}
              <path
                d="M5 3 H39 A2.5 2.5 0 0 1 41.5 5.5 V11.5 A4.5 4.5 0 0 0 41.5 20.5 V26.5 A2.5 2.5 0 0 1 39 29 H5 A2.5 2.5 0 0 1 2.5 26.5 V20.5 A4.5 4.5 0 0 0 2.5 11.5 V5.5 A2.5 2.5 0 0 1 5 3 Z"
                fill={`url(#${gradId})`}
              />

              {/* Inner dark film frame */}
              <rect x="8.5" y="6.2" width="27" height="19.6" rx="2.6" fill="#121521" />

              {/* Left film sprockets */}
              <rect x="9.9" y="8" width="2" height="2" rx="0.5" fill="#ff5460" />
              <rect x="9.9" y="11.5" width="2" height="2" rx="0.5" fill="#ff5460" />
              <rect x="9.9" y="18.5" width="2" height="2" rx="0.5" fill="#ff5460" />
              <rect x="9.9" y="22" width="2" height="2" rx="0.5" fill="#ff5460" />

              {/* Right film sprockets */}
              <rect x="32.1" y="8" width="2" height="2" rx="0.5" fill="#ff5460" />
              <rect x="32.1" y="11.5" width="2" height="2" rx="0.5" fill="#ff5460" />
              <rect x="32.1" y="18.5" width="2" height="2" rx="0.5" fill="#ff5460" />
              <rect x="32.1" y="22" width="2" height="2" rx="0.5" fill="#ff5460" />

              {/* Animated Heartbeat pulse line */}
              <path
                d="M2.5 16 H13.8 L15.8 13.2 L18 19.6 L21.4 8.6 L24.8 23.6 L27.6 12.6 L29.8 17.8 L31.6 16 H41.5"
                stroke="#ff8a8a"
                strokeWidth="2.1"
                strokeLinecap="round"
                strokeLinejoin="round"
                filter={`url(#${glowId})`}
                className="animate-cp-splash-pulse-draw"
              />
              <path
                d="M2.5 16 H13.8 L15.8 13.2 L18 19.6 L21.4 8.6 L24.8 23.6 L27.6 12.6 L29.8 17.8 L31.6 16 H41.5"
                stroke="#fff0f2"
                strokeWidth="1"
                strokeLinecap="round"
                strokeLinejoin="round"
                className="animate-cp-splash-pulse-draw"
              />
            </svg>
          </div>
        </div>

        {/* CinePulse wordmark & tagline reveal */}
        <div className="space-y-2">
          <h1 className="animate-cp-splash-wordmark font-display text-4xl font-extrabold tracking-tight text-white sm:text-5xl">
            Cine<span className="text-[#ff405e]">Pulse</span>
          </h1>
          <p className="animate-cp-splash-tagline text-[11px] font-semibold tracking-[0.26em] text-white/65 uppercase">
            Movies · Cinemas · Experiences
          </p>
        </div>

        {/* Sleek crimson-to-gold progress pulse */}
        <div className="mt-1 h-1 w-52 overflow-hidden rounded-full bg-white/10 ring-1 ring-white/10">
          <div className="animate-cp-splash-bar h-full w-full rounded-full bg-gradient-to-r from-[#d92758] via-[#ff405e] to-[#ff9f68] shadow-[0_0_12px_rgba(255,64,94,0.7)]" />
        </div>
      </div>

      <button
        type="button"
        onClick={handleSkip}
        className="absolute right-5 bottom-6 rounded-full border border-white/20 bg-white/10 px-4 py-1.5 text-xs font-medium text-white/80 backdrop-blur-md transition hover:border-white/35 hover:bg-white/20 hover:text-white"
      >
        Skip ›
      </button>
    </div>
  )
}

export default LaunchSplash
