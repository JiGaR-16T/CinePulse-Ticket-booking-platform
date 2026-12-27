import { useCallback, useEffect, useId, useRef, useState } from 'react'

const SPLASH_SEEN_KEY = 'cinepulse.splash.seen.v4'
const SPLASH_DURATION_MS = 3200
const FADE_DURATION_MS = 420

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
 * Native GPU-composited SVG + CSS opening splash recreating the glowing CinePulse
 * circular ring, notched film-strip ticket, and animated ECG heartbeat pulse.
 * Scales seamlessly across mobile, tablet, and desktop viewports with zero video frame.
 */
export function LaunchSplash({ forcePlay }: LaunchSplashProps = {}) {
  const [visible, setVisible] = useState<boolean>(() => forcePlay ?? shouldPlaySplash())
  const [exiting, setExiting] = useState(false)
  const exitTimerRef = useRef<number | null>(null)
  const uid = useId().replace(/:/g, '')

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
    try {
      window.sessionStorage.setItem(SPLASH_SEEN_KEY, '1')
    } catch {
      // Ignore storage quota errors
    }

    const completeTimer = window.setTimeout(finishSplash, SPLASH_DURATION_MS)

    return () => {
      window.clearTimeout(completeTimer)
      if (exitTimerRef.current !== null) {
        window.clearTimeout(exitTimerRef.current)
        exitTimerRef.current = null
      }
    }
  }, [visible, finishSplash])

  if (!visible) return null

  const ringGradId = `cp-ring-grad-${uid}`
  const ticketFillId = `cp-ticket-fill-${uid}`
  const ticketStrokeId = `cp-ticket-stroke-${uid}`
  const pulseGradId = `cp-pulse-grad-${uid}`
  const neonGlowId = `cp-neon-glow-${uid}`
  const pulseGlowId = `cp-pulse-glow-${uid}`

  return (
    <div
      role="status"
      aria-label="Launching CinePulse"
      data-testid="launch-splash"
      className={`cp-native-splash fixed inset-0 z-[9999] flex items-center justify-center overflow-hidden px-6 transition-all duration-400 ease-out ${
        exiting ? 'pointer-events-none scale-[1.04] opacity-0' : 'scale-100 opacity-100'
      }`}
    >
      <style>{`
        .cp-native-splash {
          background: radial-gradient(
            circle at 50% 48%,
            #0f1428 0%,
            #080b16 42%,
            #03050a 78%,
            #010205 100%
          );
          will-change: opacity, transform;
        }

        .cp-ambient-aura {
          position: absolute;
          width: min(82vw, 76dvh, 480px);
          height: min(82vw, 76dvh, 480px);
          border-radius: 9999px;
          background: radial-gradient(
            circle,
            rgba(255, 92, 92, 0.24) 0%,
            rgba(255, 64, 94, 0.1) 46%,
            transparent 72%
          );
          filter: blur(22px);
          pointer-events: none;
          animation: cpAuraPulse 2.8s ease-in-out infinite;
        }

        .cp-splash-stage {
          position: relative;
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
          animation: cpStageEnter 0.7s cubic-bezier(0.16, 1, 0.3, 1) both;
          will-change: transform, opacity;
        }

        .cp-ring-stroke {
          stroke-dasharray: 910;
          stroke-dashoffset: 910;
          animation: cpDrawRing 1.05s cubic-bezier(0.22, 1, 0.36, 1) 0.08s forwards;
        }

        .cp-ticket-body {
          opacity: 0;
          animation: cpFadeIn 0.65s ease-out 0.35s forwards;
        }

        .cp-ticket-outline {
          stroke-dasharray: 640;
          stroke-dashoffset: 640;
          animation: cpDrawTicket 1.15s cubic-bezier(0.22, 1, 0.36, 1) 0.28s forwards;
        }

        .cp-sprockets {
          opacity: 0;
          animation: cpFadeIn 0.55s ease-out 0.65s forwards;
        }

        .cp-pulse-path {
          stroke-dasharray: 460;
          stroke-dashoffset: 460;
          animation: cpDrawPulse 1.35s cubic-bezier(0.22, 1, 0.36, 1) 0.75s forwards;
        }

        .cp-pulse-core {
          stroke-dasharray: 460;
          stroke-dashoffset: 460;
          animation: cpDrawPulse 1.35s cubic-bezier(0.22, 1, 0.36, 1) 0.78s forwards;
        }

        .cp-wordmark {
          opacity: 0;
          animation: cpWordmarkIn 0.7s cubic-bezier(0.16, 1, 0.3, 1) 1.2s forwards;
        }

        @keyframes cpStageEnter {
          0% {
            opacity: 0;
            transform: scale(0.9);
          }
          100% {
            opacity: 1;
            transform: scale(1);
          }
        }

        @keyframes cpAuraPulse {
          0%, 100% {
            opacity: 0.78;
            transform: scale(0.96);
          }
          50% {
            opacity: 1;
            transform: scale(1.04);
          }
        }

        @keyframes cpDrawRing {
          to {
            stroke-dashoffset: 0;
          }
        }

        @keyframes cpDrawTicket {
          to {
            stroke-dashoffset: 0;
          }
        }

        @keyframes cpDrawPulse {
          to {
            stroke-dashoffset: 0;
          }
        }

        @keyframes cpFadeIn {
          to {
            opacity: 1;
          }
        }

        @keyframes cpWordmarkIn {
          0% {
            opacity: 0;
            transform: translateY(8px);
          }
          100% {
            opacity: 1;
            transform: translateY(0);
          }
        }
      `}</style>

      <div aria-hidden="true" className="cp-ambient-aura" />

      <div className="cp-splash-stage">
        <svg
          viewBox="0 0 360 360"
          fill="none"
          aria-hidden="true"
          className="h-auto w-[min(78vw,66dvh,340px)] sm:w-[min(64vw,68dvh,390px)] md:w-[420px] drop-shadow-[0_0_28px_rgba(255,92,92,0.34)]"
        >
          <defs>
            <linearGradient id={ringGradId} x1="40" y1="40" x2="320" y2="320" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#ffb399" />
              <stop offset="48%" stopColor="#ff6f69" />
              <stop offset="100%" stopColor="#ff4760" />
            </linearGradient>

            <linearGradient id={ticketFillId} x1="88" y1="114" x2="272" y2="246" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#121628" stopOpacity="0.92" />
              <stop offset="55%" stopColor="#1d182b" stopOpacity="0.9" />
              <stop offset="100%" stopColor="#5a242c" stopOpacity="0.72" />
            </linearGradient>

            <linearGradient id={ticketStrokeId} x1="88" y1="114" x2="272" y2="246" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#ffc3b0" />
              <stop offset="50%" stopColor="#ff6f6b" />
              <stop offset="100%" stopColor="#e8495c" />
            </linearGradient>

            <linearGradient id={pulseGradId} x1="36" y1="180" x2="324" y2="180" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#ff6f69" stopOpacity="0.25" />
              <stop offset="22%" stopColor="#ff8e7a" stopOpacity="0.9" />
              <stop offset="50%" stopColor="#ffd8cc" stopOpacity="1" />
              <stop offset="78%" stopColor="#ff6268" stopOpacity="0.9" />
              <stop offset="100%" stopColor="#ff4760" stopOpacity="0.25" />
            </linearGradient>

            <filter id={neonGlowId} x="-25%" y="-25%" width="150%" height="150%">
              <feGaussianBlur stdDeviation="3.5" result="blur" />
              <feMerge>
                <feMergeNode in="blur" />
                <feMergeNode in="SourceGraphic" />
              </feMerge>
            </filter>

            <filter id={pulseGlowId} x="-20%" y="-40%" width="140%" height="180%">
              <feGaussianBlur stdDeviation="4.5" result="blur" />
              <feMerge>
                <feMergeNode in="blur" />
                <feMergeNode in="SourceGraphic" />
              </feMerge>
            </filter>
          </defs>

          {/* Outer glowing circular outline */}
          <circle
            cx="180"
            cy="180"
            r="142"
            stroke={`url(#${ringGradId})`}
            strokeWidth="3.5"
            strokeLinecap="round"
            filter={`url(#${neonGlowId})`}
            className="cp-ring-stroke"
          />

          {/* Notched movie ticket silhouette */}
          <path
            d="M 98 118 H 262 A 10 10 0 0 1 272 128 V 158 A 18 18 0 0 0 272 202 V 232 A 10 10 0 0 1 262 242 H 98 A 10 10 0 0 1 88 232 V 202 A 18 18 0 0 0 88 158 V 128 A 10 10 0 0 1 98 118 Z"
            fill={`url(#${ticketFillId})`}
            className="cp-ticket-body"
          />
          <path
            d="M 98 118 H 262 A 10 10 0 0 1 272 128 V 158 A 18 18 0 0 0 272 202 V 232 A 10 10 0 0 1 262 242 H 98 A 10 10 0 0 1 88 232 V 202 A 18 18 0 0 0 88 158 V 128 A 10 10 0 0 1 98 118 Z"
            stroke={`url(#${ticketStrokeId})`}
            strokeWidth="3.2"
            strokeLinecap="round"
            strokeLinejoin="round"
            filter={`url(#${neonGlowId})`}
            className="cp-ticket-outline"
          />

          {/* Inner dark film frame & film-strip sprocket holes */}
          <g className="cp-sprockets">
            <rect
              x="120"
              y="132"
              width="120"
              height="96"
              rx="8"
              fill="#0b0f1c"
              fillOpacity="0.65"
              stroke="rgba(255, 130, 118, 0.22)"
              strokeWidth="1.2"
            />
            {[140, 157, 174, 191, 208].map((y) => (
              <g key={y}>
                <rect x="128" y={y} width="7" height="7" rx="1.6" fill="#ff7c72" fillOpacity="0.48" />
                <rect x="225" y={y} width="7" height="7" rx="1.6" fill="#ff7c72" fillOpacity="0.48" />
              </g>
            ))}
          </g>

          {/* Animated ECG / heartbeat pulse line */}
          <path
            d="M 38 180 H 134 L 146 164 L 157 198 L 170 138 L 184 222 L 198 152 L 210 192 L 220 180 H 322"
            stroke={`url(#${pulseGradId})`}
            strokeWidth="4.2"
            strokeLinecap="round"
            strokeLinejoin="round"
            filter={`url(#${pulseGlowId})`}
            className="cp-pulse-path"
          />
          <path
            d="M 38 180 H 134 L 146 164 L 157 198 L 170 138 L 184 222 L 198 152 L 210 192 L 220 180 H 322"
            stroke="#ffe8e0"
            strokeWidth="1.6"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="cp-pulse-core"
          />
        </svg>

        <p className="cp-wordmark mt-3 font-display text-lg font-extrabold tracking-[0.26em] text-white/90 uppercase sm:text-xl">
          Cine<span className="text-[#ff5c6c]">Pulse</span>
        </p>
      </div>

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
