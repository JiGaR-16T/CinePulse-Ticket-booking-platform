import { useEffect, useState } from 'react'
import { BrandMark } from './BrandLogo'

const SPLASH_SEEN_KEY = 'cinepulse.splash.seen.v2'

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
 * Smooth 60fps 3D cinematic opening splash featuring CinePulse's ticket-pulse logo.
 * Uses GPU-composited transform & opacity transitions (no filter blur) for a sharp,
 * continuous flow from intro into camera-lens zoom exit.
 */
export function LaunchSplash() {
  const [visible, setVisible] = useState<boolean>(() => shouldPlaySplash())
  const [isZooming, setIsZooming] = useState(false)
  const [showSkip, setShowSkip] = useState(false)

  useEffect(() => {
    if (!visible) return
    try {
      window.sessionStorage.setItem(SPLASH_SEEN_KEY, '1')
    } catch {
      // Ignore storage quota errors
    }

    const skipTimer = window.setTimeout(() => setShowSkip(true), 800)
    const zoomTimer = window.setTimeout(() => setIsZooming(true), 1750)
    const completeTimer = window.setTimeout(() => setVisible(false), 3400)

    return () => {
      window.clearTimeout(skipTimer)
      window.clearTimeout(zoomTimer)
      window.clearTimeout(completeTimer)
    }
  }, [visible])

  if (!visible) return null

  const handleSkip = () => {
    setIsZooming(true)
    window.setTimeout(() => setVisible(false), 450)
  }

  return (
    <div
      role="status"
      aria-label="Launching CinePulse"
      className={`cp-splash-container ${isZooming ? 'exiting' : ''}`}
    >
      <style>{`
        .cp-splash-container {
          position: fixed;
          inset: 0;
          z-index: 9999;
          background: #020204;
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
          overflow: hidden;
          perspective: 1200px;
          opacity: 1;
          transition: opacity 0.7s cubic-bezier(0.4, 0, 0.2, 1) 0.95s;
          will-change: opacity;
        }

        .cp-splash-container.exiting {
          opacity: 0;
          pointer-events: none;
        }

        .cp-splash-bg-glow {
          position: absolute;
          inset: 0;
          background: radial-gradient(circle at center, rgba(22, 16, 28, 0.85) 0%, rgba(2, 2, 4, 1) 78%);
          pointer-events: none;
        }

        /* Outer zoom wrapper: 1.65s smooth approach towards the viewer before dissolving */
        .cp-logo-zoom-wrap {
          position: relative;
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
          transform: translate3d(0, 0, 0) scale(1);
          opacity: 1;
          filter: blur(0px);
          transition: transform 1.65s cubic-bezier(0.45, 0, 0.82, 0.92),
                      opacity 0.65s ease-in 0.95s,
                      filter 1.15s ease-in 0.45s;
          will-change: transform, opacity, filter;
          backface-visibility: hidden;
        }

        .cp-splash-container.exiting .cp-logo-zoom-wrap {
          transform: translate3d(0, 0, 420px) scale(4.8);
          opacity: 0;
          filter: blur(5px);
        }

        /* Inner intro animation: pure transform + opacity for crisp, 60fps entry */
        .cp-logo-intro {
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
          animation: cpLogoIntro 1.15s cubic-bezier(0.16, 1, 0.3, 1) forwards;
          will-change: transform, opacity;
          backface-visibility: hidden;
        }

        .cp-splash-logo-card {
          width: 156px;
          height: 156px;
          border-radius: 26px;
          display: flex;
          align-items: center;
          justify-content: center;
          background: radial-gradient(circle at 30% 25%, rgba(30, 34, 50, 0.96), rgba(10, 12, 20, 0.99));
          border: 1px solid rgba(255, 255, 255, 0.16);
          box-shadow: 0 0 36px rgba(59, 130, 246, 0.32),
                      0 0 72px rgba(220, 38, 38, 0.24);
        }

        .cp-splash-title {
          font-family: var(--font-display, 'Montserrat', system-ui, sans-serif);
          font-size: 2rem;
          font-weight: 900;
          letter-spacing: 0.15em;
          text-transform: uppercase;
          margin-top: 1.75rem;
          text-shadow: 0 2px 18px rgba(234, 46, 57, 0.22);
          opacity: 0;
          animation: cpTextFadeIn 0.85s cubic-bezier(0.16, 1, 0.3, 1) forwards 0.25s;
          will-change: transform, opacity;
        }

        .cp-splash-subtitle {
          margin-top: 0.45rem;
          font-size: 0.7rem;
          font-weight: 600;
          letter-spacing: 0.26em;
          text-transform: uppercase;
          color: rgba(255, 255, 255, 0.6);
          opacity: 0;
          animation: cpTextFadeIn 0.85s cubic-bezier(0.16, 1, 0.3, 1) forwards 0.4s;
          will-change: transform, opacity;
        }

        .cp-skip-btn {
          position: absolute;
          bottom: 2.5rem;
          right: 2.5rem;
          background: rgba(255, 255, 255, 0.04);
          border: 1px solid rgba(255, 255, 255, 0.1);
          color: rgba(255, 255, 255, 0.55);
          font-family: monospace;
          font-size: 11px;
          letter-spacing: 0.15em;
          padding: 8px 16px;
          border-radius: 9999px;
          cursor: pointer;
          transition: all 0.25s cubic-bezier(0.16, 1, 0.3, 1);
          opacity: 0;
          transform: translateY(8px);
          backdrop-filter: blur(4px);
          z-index: 10000;
        }

        .cp-skip-btn.show {
          opacity: 1;
          transform: translateY(0);
        }

        .cp-skip-btn:hover {
          background: rgba(255, 255, 255, 0.12);
          border-color: rgba(255, 255, 255, 0.22);
          color: rgba(255, 255, 255, 0.9);
        }

        @keyframes cpLogoIntro {
          0% {
            transform: translate3d(0, 12px, -90px) scale(0.84);
            opacity: 0;
          }
          100% {
            transform: translate3d(0, 0, 0) scale(1);
            opacity: 1;
          }
        }

        @keyframes cpTextFadeIn {
          0% {
            opacity: 0;
            transform: translate3d(0, 10px, 0);
          }
          100% {
            opacity: 1;
            transform: translate3d(0, 0, 0);
          }
        }
      `}</style>

      <div aria-hidden="true" className="cp-splash-bg-glow" />

      <div className="cp-logo-zoom-wrap">
        <div className="cp-logo-intro">
          <div className="cp-splash-logo-card">
            <BrandMark width={104} height={80} />
          </div>
          <h1 className="cp-splash-title">
            <span className="text-white">Cine</span>
            <span className="text-[#ff405e]">Pulse</span>
          </h1>
          <p className="cp-splash-subtitle">Movies · Cinemas · Experiences</p>
        </div>
      </div>

      <button
        type="button"
        onClick={handleSkip}
        className={`cp-skip-btn ${showSkip ? 'show' : ''}`}
      >
        SKIP INTRO
      </button>
    </div>
  )
}

export default LaunchSplash
