import { describe, expect, it } from 'vitest'
import { computeSeatGeometry } from '../features/booking/seatGeometry'

describe('computeSeatGeometry (Prompt #28 Step 3E.4)', () => {
  it('increases distance and decreases screen coverage monotonically with rowIndex', () => {
    const front = computeSeatGeometry(0, 8, 0)
    const middle = computeSeatGeometry(4, 8, 0)
    const back = computeSeatGeometry(7, 8, 0)

    expect(front.distanceMeters).toBe(5)
    expect(middle.distanceMeters).toBe(9)
    expect(back.distanceMeters).toBe(12)

    expect(front.screenCoverageDeg).toBeGreaterThan(middle.screenCoverageDeg)
    expect(middle.screenCoverageDeg).toBeGreaterThan(back.screenCoverageDeg)
  })

  it('is symmetric for left and right seats with opposite signed horizontal angles', () => {
    const left = computeSeatGeometry(4, 8, -4)
    const right = computeSeatGeometry(4, 8, 4)

    expect(left.distanceMeters).toBe(right.distanceMeters)
    expect(left.screenCoverageDeg).toBe(right.screenCoverageDeg)
    expect(left.horizontalOffsetDeg).toBe(right.horizontalOffsetDeg)
    expect(left.signedHorizontalOffsetDeg).toBe(-right.signedHorizontalOffsetDeg)
    expect(left.sideLabel).toBe('Left')
    expect(right.sideLabel).toBe('Right')
  })

  it('assigns expected quality verdicts at thresholds', () => {
    const frontRow = computeSeatGeometry(0, 12, 0)
    expect(frontRow.verdict).toBe('Too close - neck strain')

    const idealBack = computeSeatGeometry(16, 18, 0) // 21m -> 36.9°
    expect(idealBack.verdict).toBe('Ideal view')

    const farSeat = computeSeatGeometry(30, 32, 0) // 35m -> ~22.6° < 26°
    expect(farSeat.verdict).toBe('Far - small picture')

    const sideSeat = computeSeatGeometry(12, 16, 18) // d=17m (cov 44.7° < 55°), lateral=9.9m -> 30.2° > 26°
    expect(sideSeat.verdict).toBe('Side angle - picture skewed')
  })

  it('is deterministic across repeated calls', () => {
    const a = computeSeatGeometry(5, 10, -2.5)
    const b = computeSeatGeometry(5, 10, -2.5)
    expect(a).toEqual(b)
  })
})
