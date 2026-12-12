import { useState } from 'react'
import { cn } from '../../lib/classNames'
import type { SeatLayoutItemDto } from '../../types'
import { computeSeatGeometry } from './seatGeometry'

type RowPreset = 'selected' | 'front' | 'centre' | 'back'
type ColPreset = 'selected' | 'left' | 'centre' | 'right'

export interface SeatPovPreviewProps {
  seat: SeatLayoutItemDto | null
  selectedSeats?: readonly SeatLayoutItemDto[]
  onSelectPreviewSeat?: (seat: SeatLayoutItemDto) => void
  rowsOrder: string[]
  maxColumn: number
  posterUrl?: string | null
  backdropUrl?: string | null
  compact?: boolean
}

export function SeatPovPreview({
  seat,
  selectedSeats = [],
  onSelectPreviewSeat,
  rowsOrder,
  maxColumn,
  posterUrl,
  backdropUrl,
  compact = false,
}: SeatPovPreviewProps) {
  const [rowPreset, setRowPreset] = useState<RowPreset>('selected')
  const [colPreset, setColPreset] = useState<ColPreset>('selected')
  const [sheetOpen, setSheetOpen] = useState(false)

  const totalRows = Math.max(1, rowsOrder.length)
  const defaultRowIdx = Math.floor((totalRows - 1) / 2)
  const baseRowIdx = seat ? Math.max(0, rowsOrder.indexOf(seat.row)) : defaultRowIdx
  const centerCol = (Math.max(1, maxColumn) + 1) / 2
  const baseColFromCentre = seat ? seat.column - centerCol : 0

  const effectiveRowIdx =
    rowPreset === 'front'
      ? 0
      : rowPreset === 'centre'
        ? defaultRowIdx
        : rowPreset === 'back'
          ? totalRows - 1
          : baseRowIdx

  const effectiveColFromCentre =
    colPreset === 'left'
      ? -(maxColumn / 2) + 0.5
      : colPreset === 'centre'
        ? 0
        : colPreset === 'right'
          ? maxColumn / 2 - 0.5
          : baseColFromCentre

  const metrics = computeSeatGeometry(effectiveRowIdx, totalRows, effectiveColFromCentre)
  const displayRowLabel = rowsOrder[effectiveRowIdx] ?? seat?.row ?? 'Centre'
  const isComparingPreset = rowPreset !== 'selected' || colPreset !== 'selected'
  const activeSeatLabel = isComparingPreset
    ? `Preset (${rowPreset === 'selected' ? displayRowLabel : rowPreset}, ${colPreset === 'selected' ? metrics.sideLabel : colPreset})`
    : seat
      ? `Seat ${seat.label}`
      : `Centre Row ${displayRowLabel} (Default)`

  // Compute SVG trapezoid coordinates in 320x170 viewport
  const svgW = 320
  const svgH = 170
  const distNorm = Math.min(1, Math.max(0, (metrics.distanceMeters - 5) / 14))
  const screenW = 190 - distNorm * 95
  const screenH = 82 - distNorm * 40
  const shiftX = -metrics.signedHorizontalOffsetDeg * 1.15
  const cx = svgW / 2 + shiftX
  const cy = 68 + distNorm * 10
  const skewY = Math.max(-14, Math.min(14, metrics.signedHorizontalOffsetDeg * 0.38))

  const xL = cx - screenW / 2
  const xR = cx + screenW / 2
  const yTopL = cy - screenH / 2 - skewY
  const yTopR = cy - screenH / 2 + skewY
  const yBotL = cy + screenH / 2 + skewY
  const yBotR = cy + screenH / 2 - skewY

  const rowsInFront = Math.min(5, effectiveRowIdx)
  const previewImage = backdropUrl || posterUrl || null

  const badgeToneClass =
    metrics.verdictTone === 'ideal'
      ? 'bg-emerald-500/15 text-emerald-400 border-emerald-500/30'
      : metrics.verdictTone === 'warning'
        ? 'bg-danger-bg text-danger border-danger/30'
        : 'bg-warning-bg text-warning border-seat-filling-fast/40'

  const topDownSeatX = 60 + (effectiveColFromCentre / Math.max(1, maxColumn / 2)) * 38
  const topDownSeatY = 18 + (effectiveRowIdx / Math.max(1, totalRows - 1)) * 42

  const panelBody = (
    <div className="space-y-3">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <div className="flex flex-wrap items-center gap-1.5">
            <p className="text-xs font-bold text-text-primary">{activeSeatLabel}</p>
            <span className={cn('rounded-full border px-2 py-0.5 text-[10px] font-bold', badgeToneClass)}>
              {metrics.verdict}
            </span>
          </div>
          <p className="mt-0.5 text-[11px] text-text-muted">
            Approximate view · {seat ? 'Select or hover seats to update' : 'Tap any seat to preview its view'}
          </p>
        </div>
      </div>

      {/* Multi-seat selector chips */}
      {selectedSeats.length > 1 && onSelectPreviewSeat && (
        <div className="flex flex-wrap items-center gap-1.5">
          <span className="text-[10px] font-semibold text-text-muted uppercase">Selected:</span>
          {selectedSeats.map((s) => (
            <button
              key={s.seatId}
              type="button"
              onClick={() => {
                setRowPreset('selected')
                setColPreset('selected')
                onSelectPreviewSeat(s)
              }}
              className={cn(
                'rounded-full border px-2 py-0.5 text-[11px] font-semibold transition-colors',
                seat?.seatId === s.seatId && !isComparingPreset
                  ? 'border-crimson bg-crimson text-text-inverse'
                  : 'border-border bg-surface-subtle text-text-secondary hover:border-crimson/50',
              )}
            >
              {s.label}
            </button>
          ))}
        </div>
      )}

      {/* Perspective Auditorium SVG */}
      <div className="overflow-hidden rounded-xl border border-border bg-slate-header">
        <svg
          viewBox={`0 0 ${svgW} ${svgH}`}
          className="h-40 w-full select-none"
          role="img"
          aria-label={`Perspective auditorium preview for ${activeSeatLabel}: ${metrics.verdict}`}
        >
          <defs>
            <linearGradient id="cpScreenGrad" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="var(--color-crimson)" stopOpacity="0.45" />
              <stop offset="50%" stopColor="#ffffff" stopOpacity="0.16" />
              <stop offset="100%" stopColor="var(--color-crimson)" stopOpacity="0.22" />
            </linearGradient>
            <clipPath id="cpTrapezoidScreen">
              <polygon points={`${xL},${yTopL} ${xR},${yTopR} ${xR},${yBotR} ${xL},${yBotL}`} />
            </clipPath>
          </defs>

          {/* Auditorium walls & floor rake */}
          <line x1="0" y1="0" x2={xL - 12} y2={yTopL - 6} stroke="rgba(255,255,255,0.12)" strokeWidth="1" />
          <line x1={svgW} y1="0" x2={xR + 12} y2={yTopR - 6} stroke="rgba(255,255,255,0.12)" strokeWidth="1" />
          <line x1="0" y1={svgH} x2={xL - 16} y2={yBotL + 12} stroke="rgba(255,255,255,0.12)" strokeWidth="1" />
          <line x1={svgW} y1={svgH} x2={xR + 16} y2={yBotR + 12} stroke="rgba(255,255,255,0.12)" strokeWidth="1" />

          {/* Perspective screen trapezoid */}
          <g clipPath="url(#cpTrapezoidScreen)">
            <rect x="0" y="0" width={svgW} height={svgH} fill="url(#cpScreenGrad)" />
            {previewImage && (
              <image
                href={previewImage}
                x={xL}
                y={Math.min(yTopL, yTopR)}
                width={screenW}
                height={screenH + Math.abs(skewY) * 2}
                preserveAspectRatio="xMidYMid slice"
                opacity="0.48"
              />
            )}
          </g>
          <polygon
            points={`${xL},${yTopL} ${xR},${yTopR} ${xR},${yBotR} ${xL},${yBotL}`}
            fill="none"
            stroke="var(--color-crimson)"
            strokeWidth="1.75"
          />
          <text
            x={cx}
            y={cy + 3}
            textAnchor="middle"
            fill="rgba(255,255,255,0.85)"
            fontSize="9"
            fontWeight="700"
            letterSpacing="1.4"
          >
            SCREEN
          </text>

          {/* Foreground row silhouettes */}
          {Array.from({ length: rowsInFront }).map((_, i) => {
            const ry = svgH - 8 - i * 8
            const rw = 260 - i * 24
            const rx = (svgW - rw) / 2
            return (
              <rect
                key={i}
                x={rx}
                y={ry}
                width={rw}
                height="5"
                rx="2.5"
                fill={`rgba(255,255,255,${0.14 - i * 0.02})`}
              />
            )
          })}
        </svg>
      </div>

      {/* Computed Geometry Numbers + Mini Top-Down Diagram */}
      <div className="grid grid-cols-[1fr_110px] items-center gap-2.5">
        <dl className="grid grid-cols-2 gap-2 text-[11px]">
          <div className="rounded-lg bg-surface-subtle px-2.5 py-1.5">
            <dt className="text-text-muted">Distance</dt>
            <dd className="font-bold text-text-primary">{metrics.distanceMeters} m</dd>
          </div>
          <div className="rounded-lg bg-surface-subtle px-2.5 py-1.5">
            <dt className="text-text-muted">Coverage</dt>
            <dd className="font-bold text-text-primary">{metrics.screenCoverageDeg}°</dd>
          </div>
          <div className="rounded-lg bg-surface-subtle px-2.5 py-1.5">
            <dt className="text-text-muted">Offset</dt>
            <dd className="font-bold text-text-primary">
              {metrics.horizontalOffsetDeg}° {metrics.sideLabel}
            </dd>
          </div>
          <div className="rounded-lg bg-surface-subtle px-2.5 py-1.5">
            <dt className="text-text-muted">Vertical Tilt</dt>
            <dd className="font-bold text-text-primary">{metrics.verticalAngleDeg}°</dd>
          </div>
        </dl>

        {/* Mini top-down view cone */}
        <svg
          viewBox="0 0 120 68"
          className="h-16 w-full rounded-lg border border-border bg-slate-header/90"
          aria-hidden="true"
        >
          <path d="M 22 8 Q 60 3 98 8" stroke="var(--color-crimson)" strokeWidth="2.5" fill="none" />
          <polygon
            points={`24,9 96,9 ${topDownSeatX},${topDownSeatY}`}
            fill="var(--color-crimson)"
            fillOpacity="0.18"
          />
          <circle cx={topDownSeatX} cy={topDownSeatY} r="4" fill="var(--color-crimson)" />
        </svg>
      </div>

      {/* Preset Comparison Controls (does not mutate selected seats) */}
      <div className="space-y-1.5 border-t border-border pt-2.5">
        <div className="flex flex-wrap items-center gap-1">
          <span className="mr-1 text-[10px] font-semibold text-text-muted uppercase">Row:</span>
          {(['selected', 'front', 'centre', 'back'] as const).map((preset) => (
            <button
              key={preset}
              type="button"
              onClick={() => setRowPreset(preset)}
              className={cn(
                'rounded-md px-2 py-0.5 text-[10px] font-semibold capitalize transition-colors',
                rowPreset === preset
                  ? 'bg-crimson text-text-inverse'
                  : 'bg-surface-subtle text-text-secondary hover:text-text-primary',
              )}
            >
              {preset === 'selected' ? 'My Seat' : preset}
            </button>
          ))}
        </div>
        <div className="flex flex-wrap items-center gap-1">
          <span className="mr-1 text-[10px] font-semibold text-text-muted uppercase">Col:</span>
          {(['selected', 'left', 'centre', 'right'] as const).map((preset) => (
            <button
              key={preset}
              type="button"
              onClick={() => setColPreset(preset)}
              className={cn(
                'rounded-md px-2 py-0.5 text-[10px] font-semibold capitalize transition-colors',
                colPreset === preset
                  ? 'bg-crimson text-text-inverse'
                  : 'bg-surface-subtle text-text-secondary hover:text-text-primary',
              )}
            >
              {preset === 'selected' ? 'My Col' : preset}
            </button>
          ))}
        </div>
      </div>

      <p className="sr-only" aria-live="polite">
        {activeSeatLabel}: distance {metrics.distanceMeters} metres, {metrics.verdict}
      </p>
    </div>
  )

  if (compact) {
    return (
      <div className="rounded-2xl border border-border bg-surface p-3 shadow-sm">
        <div className="flex items-center justify-between gap-2">
          <div>
            <p className="text-xs font-bold text-text-primary">
              View from my seat · {activeSeatLabel}
            </p>
            <p className="text-[11px] text-text-secondary">
              {metrics.distanceMeters} m · {metrics.verdict} (Approximate view)
            </p>
          </div>
          <button
            type="button"
            onClick={() => setSheetOpen((o) => !o)}
            className="rounded-lg border border-border bg-surface-subtle px-3 py-1.5 text-xs font-semibold text-text-primary"
          >
            {sheetOpen ? 'Hide View' : 'Preview View'}
          </button>
        </div>
        {sheetOpen && <div className="mt-3 border-t border-border pt-3">{panelBody}</div>}
      </div>
    )
  }

  return (
    <aside
      aria-label="Approximate view from seat preview"
      className="rounded-2xl border border-border bg-surface p-4 shadow-sm"
    >
      {panelBody}
    </aside>
  )
}
