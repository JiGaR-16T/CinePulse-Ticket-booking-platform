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
 * 3D cinematic opening splash inspired by Cine-Perspective-3D, featuring
 * CinePulse's ticket-pulse logo with 3D intro float, camera-lens zoom exit,
 * and a minimalist skip button.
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

    const skipTimer = window.setTimeout(() => setShowSkip(true), 1000)
    const zoomTimer = window.setTimeout(() => setIsZooming(true), 2200)
    const completeTimer = window.setTimeout(() => setVisible(false), 2850)

    return () => {
      window.clearTimeout(skipTimer)
      window.clearTimeout(zoomTimer)
      window.clearTimeout(completeTimer)
    }
  }, [visible])

  if (!visible) return null

  const handleSkip = () => {
    setIsZooming(true)
    window.setTimeout(() => setVisible(false), 320)
  }

  return (
    <div
      role="status"
      aria-label="Launching CinePulse"
      className="cp-splash-container"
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
          perspective: 1000px;
        }

        .cp-splash-bg-glow {
          position: absolute;
          inset: 0;
          background: radial-gradient(circle at center, rgba(12, 12, 16, 0.8) 0%, rgba(2, 2, 4, 1) 85%);
          pointer-events: none;
        }

        .cp-logo-container {
          position: relative;
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
          animation: cpLogoIntro 1.4s cubic-bezier(0.16, 1, 0.3, 1) forwards,
                     cpLogoFloat 4s ease-in-out infinite alternate 1.4s;
          transform-style: preserve-3d;
        }

        .cp-splash-logo-card {
          width: 160px;
          height: 160px;
          border-radius: 24px;
          display: flex;
          align-items: center;
          justify-content: center;
          background: radial-gradient(circle at 30% 25%, rgba(30, 34, 50, 0.95), rgba(10, 12, 20, 0.98));
          border: 1px solid rgba(255, 255, 255, 0.15);
          box-shadow: 0 0 40px rgba(59, 130, 246, 0.35),
                      0 0 80px rgba(220, 38, 38, 0.25);
          transition: all 0.3s ease;
        }

        .cp-splash-title {
          font-family: var(--font-display, 'Montserrat', system-ui, sans-serif);
          font-size: 2rem;
          font-weight: 900;
          letter-spacing: 0.15em;
          text-transform: uppercase;
          margin-top: 2rem;
          text-shadow: 0 0 15px rgba(255, 255, 255, 0.15),
                       0 0 30px rgba(234, 46, 57, 0.2);
          opacity: 0;
          animation: cpTextFadeIn 1s cubic-bezier(0.16, 1, 0.3, 1) forwards 0.4s;
        }

        .cp-splash-subtitle {
          margin-top: 0.5rem;
          font-size: 0.7rem;
          font-weight: 600;
          letter-spacing: 0.26em;
          text-transform: uppercase;
          color: rgba(255, 255, 255, 0.55);
          opacity: 0;
          animation: cpTextFadeIn 1s cubic-bezier(0.16, 1, 0.3, 1) forwards 0.55s;
        }

        .cp-logo-container.zoom-out {
          animation: cpLogoZoomExit 0.65s cubic-bezier(0.7, 0, 0.84, 0) forwards !important;
        }

        .cp-skip-btn {
          position: absolute;
          bottom: 2.5rem;
          right: 2.5rem;
          background: rgba(255, 255, 255, 0.02);
          border: 1px solid rgba(255, 255, 255, 0.06);
          color: rgba(255, 255, 255, 0.4);
          font-family: monospace;
          font-size: 11px;
          letter-spacing: 0.15em;
          padding: 8px 16px;
          border-radius: 9999px;
          cursor: pointer;
          transition: all 0.3s cubic-bezier(0.16, 1, 0.3, 1);
          opacity: 0;
          transform: translateY(10px);
          backdrop-filter: blur(4px);
          z-index: 10000;
        }

        .cp-skip-btn.show {
          opacity: 1;
          transform: translateY(0);
        }

        .cp-skip-btn:hover {
          background: rgba(255, 255, 255, 0.08);
          border-color: rgba(255, 255, 255, 0.15);
          color: rgba(255, 255, 255, 0.8);
          box-shadow: 0 0 15px rgba(255, 255, 255, 0.04);
        }

        @keyframes cpLogoIntro {
          0% {
            transform: scale(0.8) translateZ(-100px);
            opacity: 0;
            filter: blur(8px) brightness(0.5);
          }
          100% {
            transform: scale(1) translateZ(0);
            opacity: 1;
            filter: blur(0) brightness(1);
          }
        }

        @keyframes cpTextFadeIn {
          0% {
            opacity: 0;
            transform: translateY(10px);
          }
          100% {
            opacity: 1;
            transform: translateY(0);
          }
        }

        @keyframes cpLogoFloat {
          0% {
            transform: translateY(0) rotateX(0deg) rotateY(0deg);
          }
          100% {
            transform: translateY(-8px) rotateX(4deg) rotateY(-2deg);
          }
        }

        @keyframes cpLogoZoomExit {
          0% {
            transform: scale(1) translateZ(0);
            opacity: 1;
            filter: blur(0px) brightness(1);
          }
          30% {
            filter: blur(2px) brightness(1.5);
          }
          100% {
            transform: scale(6.5) translateZ(300px);
            opacity: 0;
            filter: blur(12px) brightness(2.5);
          }
        }
      `}</style>

      <div aria-hidden="true" className="cp-splash-bg-glow" />

      <div className={`cp-logo-container ${isZooming ? 'zoom-out' : ''}`}>
        <div className="cp-splash-logo-card">
          <BrandMark width={104} height={80} />
        </div>
        <h1 className="cp-splash-title">
          <span className="text-white">Cine</span>
          <span className="text-[#ff405e]">Pulse</span>
        </h1>
        <p className="cp-splash-subtitle">Movies · Cinemas · Experiences</p>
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
