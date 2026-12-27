import { useCallback, useEffect, useId, useRef, useState } from 'react'

const SPLASH_SEEN_KEY = 'cinepulse.splash.seen.v5'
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

const TICKET_PATH =
  'M 98 118 H 262 A 10 10 0 0 1 272 128 V 158 A 18 18 0 0 0 272 202 V 232 A 10 10 0 0 1 262 242 H 98 A 10 10 0 0 1 88 232 V 202 A 18 18 0 0 0 88 158 V 128 A 10 10 0 0 1 98 118 Z'

const PULSE_PATH =
  'M 38 180 H 134 L 146 164 L 157 198 L 170 138 L 184 222 L 198 152 L 210 192 L 220 180 H 322'

/**
 * Native GPU-composited SVG + CSS opening splash recreating the glowing CinePulse
 * circular ring, notched film-strip ticket, and animated ECG heartbeat pulse.
 * Uses pathLength="1" and layered neon strokes for 60fps rendering across mobile and desktop.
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

  return (
    <div
      role="status"
      aria-label="Launching CinePulse"
      data-testid="launch-splash"
      className={`cp-native-splash fixed inset-0 z-[9999] flex items-center justify-center overflow-hidden px-6 ${
        exiting ? 'cp-exiting pointer-events-none' : ''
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
          opacity: 1;
          transform: scale(1);
          transition: opacity 420ms ease-out, transform 420ms ease-out;
          will-change: opacity, transform;
        }

        .cp-native-splash.cp-exiting {
          opacity: 0;
          transform: scale(1.04);
        }

        .cp-ambient-aura {
          position: absolute;
          width: min(82vw, 76dvh, 480px);
          height: min(82vw, 76dvh, 480px);
          border-radius: 9999px;
          background: radial-gradient(
            circle,
            rgba(255, 92, 92, 0.28) 0%,
            rgba(255, 64, 94, 0.12) 46%,
            transparent 72%
          );
          filter: blur(24px);
          pointer-events: none;
          animation: cpAuraPulse 2.8s ease-in-out infinite;
        }

        .cp-splash-stage {
          position: relative;
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
          animation: cpStageEnter 0.65s cubic-bezier(0.16, 1, 0.3, 1) both;
          will-change: transform, opacity;
        }

        .cp-draw-1 {
          stroke-dasharray: 1;
          stroke-dashoffset: 1;
        }

        .cp-ring-anim {
          animation: cpDrawPath 1.0s cubic-bezier(0.22, 1, 0.36, 1) 0.08s forwards;
        }

        .cp-ticket-body {
          opacity: 0;
          animation: cpFadeIn 0.65s ease-out 0.32s forwards;
        }

        .cp-ticket-anim {
          animation: cpDrawPath 1.1s cubic-bezier(0.22, 1, 0.36, 1) 0.26s forwards;
        }

        .cp-sprockets {
          opacity: 0;
          animation: cpFadeIn 0.55s ease-out 0.65s forwards;
        }

        .cp-pulse-anim {
          animation: cpDrawPath 1.3s cubic-bezier(0.22, 1, 0.36, 1) 0.72s forwards;
        }

        .cp-wordmark {
          opacity: 0;
          animation: cpWordmarkIn 0.7s cubic-bezier(0.16, 1, 0.3, 1) 1.15s forwards;
        }

        @keyframes cpStageEnter {
          0% {
            opacity: 0;
            transform: scale(0.92);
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
            transform: scale(1.05);
          }
        }

        @keyframes cpDrawPath {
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
          className="h-auto w-[min(78vw,66dvh,340px)] sm:w-[min(64vw,68dvh,390px)] md:w-[420px] drop-shadow-[0_0_26px_rgba(255,92,92,0.36)]"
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
              <stop offset="0%" stopColor="#ff6f69" stopOpacity="0.3" />
              <stop offset="22%" stopColor="#ff8e7a" stopOpacity="0.95" />
              <stop offset="50%" stopColor="#ffe2d6" stopOpacity="1" />
              <stop offset="78%" stopColor="#ff6268" stopOpacity="0.95" />
              <stop offset="100%" stopColor="#ff4760" stopOpacity="0.3" />
            </linearGradient>
          </defs>

          {/* Outer glowing circular outline (layered glow + crisp core) */}
          <circle
            cx="180"
            cy="180"
            r="142"
            pathLength={1}
            stroke={`url(#${ringGradId})`}
            strokeWidth="10"
            strokeOpacity="0.22"
            strokeLinecap="round"
            className="cp-draw-1 cp-ring-anim"
          />
          <circle
            cx="180"
            cy="180"
            r="142"
            pathLength={1}
            stroke={`url(#${ringGradId})`}
            strokeWidth="3.6"
            strokeLinecap="round"
            className="cp-ring-stroke cp-draw-1 cp-ring-anim"
          />

          {/* Notched movie ticket silhouette */}
          <path d={TICKET_PATH} fill={`url(#${ticketFillId})`} className="cp-ticket-body" />
          <path
            d={TICKET_PATH}
            pathLength={1}
            stroke={`url(#${ticketStrokeId})`}
            strokeWidth="8.5"
            strokeOpacity="0.22"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="cp-draw-1 cp-ticket-anim"
          />
          <path
            d={TICKET_PATH}
            pathLength={1}
            stroke={`url(#${ticketStrokeId})`}
            strokeWidth="3.2"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="cp-ticket-outline cp-draw-1 cp-ticket-anim"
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
                <rect x="128" y={y} width="7" height="7" rx="1.6" fill="#ff7c72" fillOpacity="0.52" />
                <rect x="225" y={y} width="7" height="7" rx="1.6" fill="#ff7c72" fillOpacity="0.52" />
              </g>
            ))}
          </g>

          {/* Animated ECG / heartbeat pulse line (halo + neon + bright core) */}
          <path
            d={PULSE_PATH}
            pathLength={1}
            stroke={`url(#${pulseGradId})`}
            strokeWidth="11"
            strokeOpacity="0.25"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="cp-draw-1 cp-pulse-anim"
          />
          <path
            d={PULSE_PATH}
            pathLength={1}
            stroke={`url(#${pulseGradId})`}
            strokeWidth="4.4"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="cp-pulse-path cp-draw-1 cp-pulse-anim"
          />
          <path
            d={PULSE_PATH}
            pathLength={1}
            stroke="#fff0ea"
            strokeWidth="1.8"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="cp-draw-1 cp-pulse-anim"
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
