import { useId } from 'react'
import { cn } from '../../lib/classNames'

export interface BrandMarkProps {
  width?: number
  height?: number
  className?: string
}

export function BrandMark({ width = 42, height = 32, className }: BrandMarkProps) {
  const uid = useId().replace(/:/g, '')
  const gradId = `cp-ticket-grad-${uid}`
  const glowId = `cp-pulse-glow-${uid}`

  return (
    <svg
      width={width}
      height={height}
      viewBox="0 0 44 34"
      fill="none"
      aria-hidden="true"
      className={cn('shrink-0 drop-shadow-[0_2px_6px_rgba(255,77,90,0.35)]', className)}
    >
      <defs>
        <linearGradient id={gradId} x1="2" y1="4" x2="42" y2="30" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#d92758" />
          <stop offset="55%" stopColor="#ff3f5c" />
          <stop offset="100%" stopColor="#ff6a54" />
        </linearGradient>
        <filter id={glowId} x="-20%" y="-25%" width="140%" height="150%">
          <feGaussianBlur stdDeviation="1.1" result="blur" />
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

      {/* Heartbeat pulse line */}
      <path
        d="M2.5 16 H13.8 L15.8 13.2 L18 19.6 L21.4 8.6 L24.8 23.6 L27.6 12.6 L29.8 17.8 L31.6 16 H41.5"
        stroke="#ff8a8a"
        strokeWidth="2.1"
        strokeLinecap="round"
        strokeLinejoin="round"
        filter={`url(#${glowId})`}
      />
      <path
        d="M2.5 16 H13.8 L15.8 13.2 L18 19.6 L21.4 8.6 L24.8 23.6 L27.6 12.6 L29.8 17.8 L31.6 16 H41.5"
        stroke="#fff0f2"
        strokeWidth="1"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  )
}

export interface BrandLogoProps {
  subtitle?: string
  compact?: boolean
  className?: string
}

export function BrandLogo({
  subtitle = 'TICKET BOOKING',
  compact = false,
  className,
}: BrandLogoProps) {
  const iconWidth = compact ? 34 : 42
  const iconHeight = compact ? 26 : 32

  return (
    <span className={cn('inline-flex shrink-0 items-center gap-2.5 select-none', className)}>
      <BrandMark width={iconWidth} height={iconHeight} />

      <span className="flex flex-col leading-none">
        <span
          className={cn(
            'font-extrabold tracking-tight',
            compact ? 'text-base' : 'text-lg',
          )}
        >
          <span className="sr-only">CinePulse</span>
          <span aria-hidden="true">
            <span className="text-text-inverse">Cine</span>
            <span className="text-[#ff405e]">Pulse</span>
          </span>
        </span>
        {subtitle && (
          <span
            className={cn(
              'mt-0.5 font-semibold uppercase text-text-inverse/70',
              compact ? 'text-[8px] tracking-[0.18em]' : 'text-[9px] tracking-[0.24em]',
            )}
          >
            {subtitle}
          </span>
        )}
      </span>
    </span>
  )
}
