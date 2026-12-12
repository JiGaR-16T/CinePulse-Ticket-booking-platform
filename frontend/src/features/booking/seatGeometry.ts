/**
 * Documented auditorium viewing geometry model (Prompt #28 D5 / Step 3E.4).
 * All calculations produce an APPROXIMATE view based on standard multiplex dimensions.
 */
export const AUDITORIUM_GEOMETRY = {
  screenWidthMeters: 14.0,
  screenBottomMeters: 1.5,
  screenHeightMeters: 6.0,
  firstRowDistanceMeters: 5.0,
  rowPitchMeters: 1.0,
  floorRakePerRowMeters: 0.2,
  seatPitchMeters: 0.55,
  eyeHeightAboveFloorMeters: 1.1,
} as const

export const VIEW_QUALITY_THRESHOLDS = {
  tooCloseCoverageDeg: 55,
  slightlyCloseCoverageDeg: 42,
  farCoverageDeg: 26,
  sideAngleDeg: 26,
} as const

export type SeatViewVerdict =
  | 'Ideal view'
  | 'Slightly close'
  | 'Too close - neck strain'
  | 'Far - small picture'
  | 'Side angle - picture skewed'

export interface SeatGeometryMetrics {
  rowIndex: number
  totalRows: number
  seatIndexFromCentre: number
  distanceMeters: number
  lateralOffsetMeters: number
  horizontalOffsetDeg: number
  signedHorizontalOffsetDeg: number
  screenCoverageDeg: number
  verticalAngleDeg: number
  verdict: SeatViewVerdict
  verdictTone: 'ideal' | 'caution' | 'warning'
  sideLabel: 'Center' | 'Left' | 'Right'
}

const RAD_TO_DEG = 180 / Math.PI

export function computeSeatGeometry(
  rowIndex: number,
  totalRows: number,
  seatIndexFromCentre: number,
): SeatGeometryMetrics {
  const safeRow = Math.max(0, rowIndex)
  const safeTotalRows = Math.max(1, totalRows)
  const g = AUDITORIUM_GEOMETRY

  const distanceMeters = g.firstRowDistanceMeters + safeRow * g.rowPitchMeters
  const lateralOffsetMeters = seatIndexFromCentre * g.seatPitchMeters

  const signedRad = Math.atan2(lateralOffsetMeters, distanceMeters)
  const signedHorizontalOffsetDeg = Number((signedRad * RAD_TO_DEG).toFixed(1))
  const horizontalOffsetDeg = Number(Math.abs(signedHorizontalOffsetDeg).toFixed(1))

  const coverageRad = 2 * Math.atan((g.screenWidthMeters / 2) / distanceMeters)
  const screenCoverageDeg = Number((coverageRad * RAD_TO_DEG).toFixed(1))

  const screenCenterY = g.screenBottomMeters + g.screenHeightMeters / 2
  const eyeY = safeRow * g.floorRakePerRowMeters + g.eyeHeightAboveFloorMeters
  const verticalAngleDeg = Number(
    (Math.atan2(screenCenterY - eyeY, distanceMeters) * RAD_TO_DEG).toFixed(1),
  )

  let verdict: SeatViewVerdict = 'Ideal view'
  let verdictTone: SeatGeometryMetrics['verdictTone'] = 'ideal'

  if (screenCoverageDeg > VIEW_QUALITY_THRESHOLDS.tooCloseCoverageDeg) {
    verdict = 'Too close - neck strain'
    verdictTone = 'warning'
  } else if (horizontalOffsetDeg > VIEW_QUALITY_THRESHOLDS.sideAngleDeg) {
    verdict = 'Side angle - picture skewed'
    verdictTone = 'caution'
  } else if (screenCoverageDeg > VIEW_QUALITY_THRESHOLDS.slightlyCloseCoverageDeg) {
    verdict = 'Slightly close'
    verdictTone = 'caution'
  } else if (screenCoverageDeg < VIEW_QUALITY_THRESHOLDS.farCoverageDeg) {
    verdict = 'Far - small picture'
    verdictTone = 'caution'
  }

  const sideLabel: SeatGeometryMetrics['sideLabel'] =
    Math.abs(seatIndexFromCentre) < 0.75
      ? 'Center'
      : seatIndexFromCentre < 0
        ? 'Left'
        : 'Right'

  return {
    rowIndex: safeRow,
    totalRows: safeTotalRows,
    seatIndexFromCentre,
    distanceMeters: Number(distanceMeters.toFixed(1)),
    lateralOffsetMeters: Number(lateralOffsetMeters.toFixed(2)),
    horizontalOffsetDeg,
    signedHorizontalOffsetDeg,
    screenCoverageDeg,
    verticalAngleDeg,
    verdict,
    verdictTone,
    sideLabel,
  }
}
