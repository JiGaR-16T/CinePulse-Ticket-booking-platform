/**
 * Procedural assets for the 3D cinema seat preview:
 *  - realistic seat models (standard fabric chair, premium chair, leather recliner)
 *  - canvas-generated textures (carpet, acoustic fabric, wood, wall-washer light cones, glows)
 *  - row layout helper that gives recliner rows extra legroom / width
 *
 * Every geometry here is built ONCE per kind and shared across all seats, so the
 * auditorium stays light on GPU memory even with hundreds of seats.
 */
import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js'
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js'
import type { SeatLayoutItemDto } from '../../types'

export type SeatKind = 'standard' | 'premium' | 'recliner'
export type SeatVisualState = 'available' | 'best' | 'hover' | 'selected' | 'booked'

export function classifySeatKind(categoryName: string | null | undefined): SeatKind {
  const n = (categoryName ?? '').toUpperCase()
  if (n.includes('RECLIN') || n.includes('LOUNGER') || n.includes('SOFA') || n.includes('BED')) return 'recliner'
  if (n.includes('PREM') || n.includes('VIP') || n.includes('GOLD') || n.includes('LUX') || n.includes('PLAT')) {
    return 'premium'
  }
  return 'standard'
}

export const SEAT_KIND_SPEC: Record<
  SeatKind,
  { gapX: number; depth: number; rise: number; eyeY: number; eyeZ: number }
> = {
  standard: { gapX: 0.9, depth: 1.22, rise: 0.34, eyeY: 1.2, eyeZ: -0.2 },
  premium: { gapX: 0.98, depth: 1.34, rise: 0.36, eyeY: 1.22, eyeZ: -0.18 },
  recliner: { gapX: 1.3, depth: 1.95, rise: 0.42, eyeY: 1.12, eyeZ: 0.1 },
}

/* ------------------------------------------------------------------ */
/* Row layout                                                          */
/* ------------------------------------------------------------------ */

export interface RowLayout {
  row: string
  index: number
  kind: SeatKind
  z: number
  y: number
  depth: number
  gapX: number
  arcRadius: number
}

export interface AuditoriumLayout {
  rows: RowLayout[]
  byRow: Map<string, RowLayout>
  lastZ: number
  lastY: number
  maxHalfWidth: number
}

export const ARC_RADIUS_BASE = 26

export function buildRowLayout(
  seats: readonly SeatLayoutItemDto[],
  rowsOrder: readonly string[],
  maxColumn: number,
  firstRowZ: number,
): AuditoriumLayout {
  const counts = new Map<string, Record<SeatKind, number>>()
  for (const s of seats) {
    const c = counts.get(s.row) ?? { standard: 0, premium: 0, recliner: 0 }
    c[classifySeatKind(s.categoryName)] += 1
    counts.set(s.row, c)
  }

  const rows: RowLayout[] = []
  const byRow = new Map<string, RowLayout>()
  let z = firstRowZ
  let y = 0
  let maxHalfWidth = 0
  const cols = Math.max(1, maxColumn)

  rowsOrder.forEach((row, index) => {
    const c = counts.get(row) ?? { standard: 1, premium: 0, recliner: 0 }
    let kind: SeatKind = 'standard'
    if (c.recliner >= c.premium && c.recliner >= c.standard && c.recliner > 0) kind = 'recliner'
    else if (c.premium >= c.standard && c.premium > 0) kind = 'premium'
    const spec = SEAT_KIND_SPEC[kind]
    if (index > 0) {
      const prev = rows[index - 1]
      z += (prev.depth + spec.depth) / 2
      y += spec.rise
    }
    const layout: RowLayout = {
      row,
      index,
      kind,
      z,
      y,
      depth: spec.depth,
      gapX: spec.gapX,
      // one shared radius keeps every curved tier perfectly flush with the next
      arcRadius: ARC_RADIUS_BASE,
    }
    rows.push(layout)
    byRow.set(row, layout)
    maxHalfWidth = Math.max(maxHalfWidth, ((cols - 1) / 2) * spec.gapX + spec.gapX / 2)
  })

  const last = rows[rows.length - 1]
  return {
    rows,
    byRow,
    lastZ: last ? last.z : firstRowZ,
    lastY: last ? last.y : 0,
    maxHalfWidth: Math.max(maxHalfWidth, 3),
  }
}

/** Forward bend of a row's arc at lateral offset x (rows curve toward the screen). */
export function arcBend(x: number, radius: number) {
  return (x * x) / (2 * radius)
}

/* ------------------------------------------------------------------ */
/* Geometry helpers                                                    */
/* ------------------------------------------------------------------ */

function rbox(w: number, h: number, d: number, r: number, x: number, y: number, z: number, rx = 0, segs = 2) {
  const radius = Math.max(0.002, Math.min(r, Math.min(w, h, d) / 2 - 0.002))
  const g = new RoundedBoxGeometry(w, h, d, segs, radius)
  if (rx) g.rotateX(rx)
  g.translate(x, y, z)
  return g
}

function cyl(rTop: number, rBot: number, h: number, x: number, y: number, z: number, open = false, rx = 0) {
  const g = new THREE.CylinderGeometry(rTop, rBot, h, 12, 1, open)
  if (rx) g.rotateX(rx)
  g.translate(x, y, z)
  return g
}

function merge(parts: THREE.BufferGeometry[]): THREE.BufferGeometry {
  const prepared = parts.map((g) => {
    const n = g.index ? g.toNonIndexed() : g
    if (n !== g) g.dispose()
    for (const name of Object.keys(n.attributes)) {
      if (name !== 'position' && name !== 'normal' && name !== 'uv') n.deleteAttribute(name)
    }
    return n
  })
  const merged = mergeGeometries(prepared, false)
  prepared.forEach((g) => g.dispose())
  if (!merged) throw new Error('Failed to merge seat geometry')
  merged.computeBoundingSphere()
  return merged
}

export interface StandardSeatGeometry {
  kind: 'standard' | 'premium'
  /** Backrest + lumbar (+ headrest) – upholstered, static */
  upholstery: THREE.BufferGeometry
  /** Folding seat cushion, pivot at its back edge */
  cushion: THREE.BufferGeometry
  cushionPivot: THREE.Vector3
  /** Plastic back shell, end standards */
  frame: THREE.BufferGeometry
  /** Leatherette armrest pads */
  armPads: THREE.BufferGeometry
  /** Chrome cup holder rings */
  metal: THREE.BufferGeometry
  shadowSize: [number, number]
}

let cachedStdGeo: StandardSeatGeometry | null = null
let cachedPremGeo: StandardSeatGeometry | null = null
let cachedReclinerGeo: ReclinerSeatGeometry | null = null
let cachedTextures: CinemaTextures | null = null

export function getSharedStandardSeatGeometry(premium: boolean): StandardSeatGeometry {
  if (premium) {
    if (!cachedPremGeo) cachedPremGeo = buildStandardSeatGeometry(true)
    return cachedPremGeo
  }
  if (!cachedStdGeo) cachedStdGeo = buildStandardSeatGeometry(false)
  return cachedStdGeo
}

export function getSharedReclinerGeometry(): ReclinerSeatGeometry {
  if (!cachedReclinerGeo) cachedReclinerGeo = buildReclinerGeometry()
  return cachedReclinerGeo
}

export function getSharedCinemaTextures(): CinemaTextures {
  if (!cachedTextures) cachedTextures = createCinemaTextures()
  return cachedTextures
}

export function buildStandardSeatGeometry(premium: boolean): StandardSeatGeometry {
  const w = premium ? 0.6 : 0.54
  const armX = w / 2 + 0.065
  const tilt = premium ? 0.2 : 0.16
  const backH = premium ? 0.76 : 0.7
  const backY = 0.84

  const upholsteryParts = [
    rbox(w, backH, 0.12, 0.055, 0, backY, 0.25, tilt),
    // tufted horizontal channels give the classic cinema-chair look
    rbox(w - 0.05, 0.17, 0.05, 0.025, 0, backY + 0.18, 0.2 + 0.03, tilt),
    rbox(w - 0.05, 0.17, 0.05, 0.025, 0, backY - 0.01, 0.2, tilt),
    rbox(w - 0.06, 0.2, 0.07, 0.03, 0, backY - 0.2, 0.18 - 0.03, tilt),
  ]
  if (premium) {
    upholsteryParts.push(rbox(w - 0.14, 0.2, 0.11, 0.05, 0, backY + backH / 2 + 0.08, 0.33, tilt))
  }
  const upholstery = merge(upholsteryParts)

  const cushion = merge([
    rbox(w - 0.02, 0.12, 0.48, 0.05, 0, 0, -0.22),
    rbox(w - 0.02, 0.14, 0.12, 0.06, 0, 0.008, -0.42),
  ])

  const shellH = backH + (premium ? 0.12 : 0.06)
  const frame = merge([
    rbox(w + 0.04, shellH, 0.045, 0.02, 0, backY + (premium ? 0.05 : 0.02), 0.325, tilt),
    rbox(0.055, 0.6, 0.52, 0.02, -armX, 0.3, 0.05),
    rbox(0.055, 0.6, 0.52, 0.02, armX, 0.3, 0.05),
    // seat pan under the cushion hinge
    rbox(w - 0.04, 0.05, 0.12, 0.015, 0, 0.34, 0.12),
  ])

  const armPads = merge([
    rbox(0.1, 0.05, 0.54, 0.022, -armX, 0.625, 0.03),
    rbox(0.1, 0.05, 0.54, 0.022, armX, 0.625, 0.03),
  ])

  const metal = merge([
    cyl(0.042, 0.038, 0.05, -armX, 0.648, -0.19, true),
    cyl(0.042, 0.038, 0.05, armX, 0.648, -0.19, true),
  ])

  return {
    kind: premium ? 'premium' : 'standard',
    upholstery,
    cushion,
    cushionPivot: new THREE.Vector3(0, 0.42, 0.15),
    frame,
    armPads,
    metal,
    shadowSize: [w + 0.5, 1.0],
  }
}

export interface ReclinerSeatGeometry {
  kind: 'recliner'
  /** Base, seat cushion, padded arms – leather, static */
  upholstery: THREE.BufferGeometry
  /** Pillow-stacked backrest + headrest, pivots to recline */
  back: THREE.BufferGeometry
  backPivot: THREE.Vector3
  /** Leg rest that swings out when reclined */
  footrest: THREE.BufferGeometry
  footPivot: THREE.Vector3
  /** Black plinth + cup holder wells */
  frame: THREE.BufferGeometry
  /** Chrome cup holder rings + control button */
  metal: THREE.BufferGeometry
  shadowSize: [number, number]
}

export function buildReclinerGeometry(): ReclinerSeatGeometry {
  const armX = 0.5
  const upholstery = merge([
    // chunky base box
    rbox(0.8, 0.3, 0.8, 0.06, 0, 0.18, 0.02),
    // plush seat cushion, slightly domed
    rbox(0.78, 0.17, 0.74, 0.08, 0, 0.415, -0.02),
    rbox(0.74, 0.1, 0.16, 0.05, 0, 0.47, -0.34),
    // big padded arms
    rbox(0.19, 0.6, 1.02, 0.08, -armX, 0.33, 0.04),
    rbox(0.19, 0.6, 1.02, 0.08, armX, 0.33, 0.04),
    // pillow tops on arms
    rbox(0.21, 0.08, 0.94, 0.04, -armX, 0.65, 0.03),
    rbox(0.21, 0.08, 0.94, 0.04, armX, 0.65, 0.03),
  ])

  // Backrest built relative to its hinge pivot (bottom-back of seat)
  const back = merge([
    rbox(0.84, 1.04, 0.16, 0.07, 0, 0.5, 0.08),
    rbox(0.76, 0.28, 0.22, 0.11, 0, 0.17, -0.05),
    rbox(0.77, 0.28, 0.25, 0.12, 0, 0.44, -0.06),
    rbox(0.75, 0.26, 0.23, 0.11, 0, 0.7, -0.05),
    rbox(0.62, 0.2, 0.22, 0.09, 0, 0.94, -0.04),
  ])

  // Leg rest hangs down from hinge at the seat front edge
  const footrest = merge([rbox(0.72, 0.32, 0.1, 0.045, 0, -0.16, 0)])

  const frame = merge([
    rbox(0.84, 0.05, 0.86, 0.015, 0, 0.025, 0.02),
    rbox(1.16, 0.035, 1.06, 0.012, 0, 0.0175, 0.04),
    cyl(0.04, 0.04, 0.012, -armX, 0.66, -0.3),
    cyl(0.04, 0.04, 0.012, armX, 0.66, -0.3),
  ])

  const metal = merge([
    cyl(0.05, 0.046, 0.04, -armX, 0.692, -0.3, true),
    cyl(0.05, 0.046, 0.04, armX, 0.692, -0.3, true),
    rbox(0.05, 0.03, 0.12, 0.01, armX + 0.075, 0.55, -0.38),
  ])

  return {
    kind: 'recliner',
    upholstery,
    back,
    backPivot: new THREE.Vector3(0, 0.5, 0.36),
    footrest,
    footPivot: new THREE.Vector3(0, 0.38, -0.46),
    frame,
    metal,
    shadowSize: [1.5, 1.5],
  }
}

/* ------------------------------------------------------------------ */
/* Seat materials                                                      */
/* ------------------------------------------------------------------ */

type Palette = Record<SeatVisualState, { color: number; emissive: number; emissiveIntensity: number }>

const FABRIC_PALETTE: Palette = {
  available: { color: 0x7a1424, emissive: 0x000000, emissiveIntensity: 0 },
  best: { color: 0x861b26, emissive: 0x2a1500, emissiveIntensity: 0.6 },
  hover: { color: 0x10b981, emissive: 0x059669, emissiveIntensity: 1.35 },
  selected: { color: 0xff3a64, emissive: 0xd4123d, emissiveIntensity: 0.75 },
  booked: { color: 0x2c2d33, emissive: 0x000000, emissiveIntensity: 0 },
}

const PREMIUM_PALETTE: Palette = {
  available: { color: 0x5d1022, emissive: 0x000000, emissiveIntensity: 0 },
  best: { color: 0x6b1626, emissive: 0x2a1500, emissiveIntensity: 0.6 },
  hover: { color: 0x10b981, emissive: 0x059669, emissiveIntensity: 1.35 },
  selected: { color: 0xff3a64, emissive: 0xd4123d, emissiveIntensity: 0.75 },
  booked: { color: 0x2a2a30, emissive: 0x000000, emissiveIntensity: 0 },
}

const LEATHER_PALETTE: Palette = {
  available: { color: 0x7c2a24, emissive: 0x000000, emissiveIntensity: 0 },
  best: { color: 0x8a3226, emissive: 0x2a1500, emissiveIntensity: 0.55 },
  hover: { color: 0x10b981, emissive: 0x059669, emissiveIntensity: 1.35 },
  selected: { color: 0xff4068, emissive: 0xd4123d, emissiveIntensity: 0.7 },
  booked: { color: 0x302b2a, emissive: 0x000000, emissiveIntensity: 0 },
}

export type SeatMaterialSet = Record<SeatKind, Record<SeatVisualState, THREE.MeshStandardMaterial>>

export function createSeatMaterials(fabricBump: THREE.Texture, leatherBump: THREE.Texture): SeatMaterialSet {
  const states: SeatVisualState[] = ['available', 'best', 'hover', 'selected', 'booked']
  const build = (palette: Palette, leather: boolean) => {
    const out = {} as Record<SeatVisualState, THREE.MeshStandardMaterial>
    for (const s of states) {
      const p = palette[s]
      const color = new THREE.Color(p.color)
      out[s] = leather
        ? new THREE.MeshStandardMaterial({
            color,
            roughness: s === 'booked' ? 0.72 : 0.36,
            metalness: s === 'booked' ? 0.02 : 0.1,
            bumpMap: leatherBump,
            bumpScale: 1.2,
            emissive: new THREE.Color(p.emissive),
            emissiveIntensity: p.emissiveIntensity,
          })
        : new THREE.MeshStandardMaterial({
            color,
            roughness: 0.88,
            metalness: 0.03,
            bumpMap: fabricBump,
            bumpScale: 1.5,
            emissive: new THREE.Color(p.emissive),
            emissiveIntensity: p.emissiveIntensity,
          })
    }
    return out
  }
  return {
    standard: build(FABRIC_PALETTE, false),
    premium: build(PREMIUM_PALETTE, false),
    recliner: build(LEATHER_PALETTE, true),
  }
}

/* ------------------------------------------------------------------ */
/* Canvas textures                                                     */
/* ------------------------------------------------------------------ */

function makeCanvas(w: number, h: number) {
  const canvas = document.createElement('canvas')
  canvas.width = w
  canvas.height = h
  return { canvas, ctx: canvas.getContext('2d') }
}

/** Small deterministic PRNG so textures look identical every load */
function rng(seed: number) {
  let s = seed >>> 0
  return () => {
    s = (s + 0x6d2b79f5) >>> 0
    let t = s
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

function finish(canvas: HTMLCanvasElement, color: boolean, repeat?: [number, number]) {
  const tex = new THREE.CanvasTexture(canvas)
  if (color) tex.colorSpace = THREE.SRGBColorSpace
  if (repeat) {
    tex.wrapS = THREE.RepeatWrapping
    tex.wrapT = THREE.RepeatWrapping
    tex.repeat.set(repeat[0], repeat[1])
  }
  tex.anisotropy = 4
  tex.needsUpdate = true
  return tex
}

function noiseTexture(seed: number, size: number, grain: number, stretchY = 1) {
  const { canvas, ctx } = makeCanvas(size, size)
  if (ctx) {
    const img = ctx.createImageData(size, size)
    const rand = rng(seed)
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const i = (y * size + x) * 4
        const v = 128 + (rand() - 0.5) * grain + Math.sin((x * 0.9 + y * 0.05 * stretchY) * 0.8) * 6
        img.data[i] = img.data[i + 1] = img.data[i + 2] = v
        img.data[i + 3] = 255
      }
    }
    ctx.putImageData(img, 0, 0)
  }
  return finish(canvas, false, [3, 3])
}

function leatherTexture() {
  const size = 128
  const { canvas, ctx } = makeCanvas(size, size)
  if (ctx) {
    ctx.fillStyle = 'rgb(140,140,140)'
    ctx.fillRect(0, 0, size, size)
    const rand = rng(77)
    // pebble grain: soft dark cells
    for (let i = 0; i < 650; i++) {
      const x = rand() * size
      const y = rand() * size
      const r = 0.8 + rand() * 2.2
      const shade = 90 + rand() * 70
      ctx.fillStyle = `rgba(${shade},${shade},${shade},0.55)`
      ctx.beginPath()
      ctx.arc(x, y, r, 0, Math.PI * 2)
      ctx.fill()
    }
  }
  return finish(canvas, false, [2, 2])
}

export interface CinemaTextures {
  fabricBump: THREE.Texture
  leatherBump: THREE.Texture
  carpet: THREE.Texture
  carpetBump: THREE.Texture
  wallFabric: THREE.Texture
  wood: THREE.Texture
  wallWash: THREE.Texture
  radial: THREE.Texture
  contactShadow: THREE.Texture
  exitSign: THREE.Texture
  all: THREE.Texture[]
}

export function createCinemaTextures(): CinemaTextures {
  const fabricBump = noiseTexture(11, 64, 90)
  const leatherBump = leatherTexture()

  // Dark patterned cinema carpet (fast ImageData pixel fill)
  const carpetSize = 128
  const carpetCanvas = makeCanvas(carpetSize, carpetSize)
  if (carpetCanvas.ctx) {
    const ctx = carpetCanvas.ctx
    const img = ctx.createImageData(carpetSize, carpetSize)
    const rand = rng(5)
    for (let i = 0; i < img.data.length; i += 4) {
      const v = (rand() * 14) | 0
      img.data[i] = 23 + v
      img.data[i + 1] = 18 + (v >> 1)
      img.data[i + 2] = 26 + (v >> 1)
      img.data[i + 3] = 255
    }
    ctx.putImageData(img, 0, 0)
    ctx.strokeStyle = 'rgba(120,40,60,0.18)'
    ctx.lineWidth = 1.5
    for (let k = 0; k < 2; k++) {
      ctx.beginPath()
      for (let x = 0; x <= carpetSize; x += 8) {
        const y = 32 + k * 64 + Math.sin((x / carpetSize) * Math.PI * 4) * 10
        if (x === 0) ctx.moveTo(x, y)
        else ctx.lineTo(x, y)
      }
      ctx.stroke()
    }
  }
  const carpet = finish(carpetCanvas.canvas, true, [6, 6])
  const carpetBump = noiseTexture(23, 64, 120)
  carpetBump.repeat.set(10, 10)

  // Acoustic wall fabric (subtle vertical weave)
  const wallCanvas = makeCanvas(64, 64)
  if (wallCanvas.ctx) {
    const ctx = wallCanvas.ctx
    ctx.fillStyle = '#2a2523'
    ctx.fillRect(0, 0, 64, 64)
    const rand = rng(9)
    for (let x = 0; x < 64; x += 2) {
      const v = Math.floor(rand() * 14)
      ctx.fillStyle = `rgba(${50 + v},${44 + v},${40 + v},0.45)`
      ctx.fillRect(x, 0, 1, 64)
    }
  }
  const wallFabric = finish(wallCanvas.canvas, true, [2, 4])

  // Warm walnut wood grain for wall fins / step nosings
  const woodCanvas = makeCanvas(32, 128)
  if (woodCanvas.ctx) {
    const ctx = woodCanvas.ctx
    ctx.fillStyle = '#4a2e1f'
    ctx.fillRect(0, 0, 32, 128)
    const rand = rng(31)
    for (let i = 0; i < 36; i++) {
      const x = rand() * 32
      ctx.strokeStyle = `rgba(${30 + rand() * 30},${16 + rand() * 14},${8},${0.25 + rand() * 0.3})`
      ctx.lineWidth = 0.6 + rand() * 1.2
      ctx.beginPath()
      ctx.moveTo(x, 0)
      for (let y = 0; y <= 128; y += 16) ctx.lineTo(x + Math.sin(y * 0.05 + i) * 2.0, y)
      ctx.stroke()
    }
  }
  const wood = finish(woodCanvas.canvas, true, [1, 3])

  // Wall-washer sconce light: an up-cone + down-cone "hourglass" of warm light
  const ww = 64
  const wh = 128
  const washCanvas = makeCanvas(ww, wh)
  if (washCanvas.ctx) {
    const ctx = washCanvas.ctx
    const img = ctx.createImageData(ww, wh)
    const cx = ww / 2
    const cy = wh / 2
    for (let y = 0; y < wh; y++) {
      for (let x = 0; x < ww; x++) {
        const dy = (y - cy) / (wh / 2)
        const dx = (x - cx) / (ww / 2)
        const ady = Math.abs(dy)
        const spread = 0.06 + ady * 0.62
        const edge = 1 - THREE.MathUtils.smoothstep(Math.abs(dx), spread * 0.55, spread)
        const along = Math.pow(1 - THREE.MathUtils.clamp(ady, 0, 1), 1.6)
        const hot = Math.exp(-((dx * dx) / 0.004 + (dy * dy) / 0.01)) * 0.9
        const core = Math.exp(-(dx * dx) / (0.02 + ady * 0.05)) * 0.35
        let v = edge * along * (0.75 + core) + hot
        v = Math.min(1, v)
        const i = (y * ww + x) * 4
        img.data[i] = 255
        img.data[i + 1] = 255
        img.data[i + 2] = 255
        img.data[i + 3] = Math.round(v * 255)
      }
    }
    ctx.putImageData(img, 0, 0)
  }
  const wallWash = finish(washCanvas.canvas, true)

  // Soft radial glow
  const radialCanvas = makeCanvas(128, 128)
  if (radialCanvas.ctx) {
    const ctx = radialCanvas.ctx
    const g = ctx.createRadialGradient(64, 64, 0, 64, 64, 64)
    g.addColorStop(0, 'rgba(255,255,255,1)')
    g.addColorStop(0.35, 'rgba(255,255,255,0.45)')
    g.addColorStop(1, 'rgba(255,255,255,0)')
    ctx.fillStyle = g
    ctx.fillRect(0, 0, 128, 128)
  }
  const radial = finish(radialCanvas.canvas, true)

  // Contact shadow under seats (grounds them on the carpet)
  const shadowCanvas = makeCanvas(128, 128)
  if (shadowCanvas.ctx) {
    const ctx = shadowCanvas.ctx
    const g = ctx.createRadialGradient(64, 64, 6, 64, 64, 64)
    g.addColorStop(0, 'rgba(0,0,0,0.85)')
    g.addColorStop(0.55, 'rgba(0,0,0,0.45)')
    g.addColorStop(1, 'rgba(0,0,0,0)')
    ctx.fillStyle = g
    ctx.fillRect(0, 0, 128, 128)
  }
  const contactShadow = finish(shadowCanvas.canvas, true)

  // Green EXIT sign
  const exitCanvas = makeCanvas(256, 96)
  if (exitCanvas.ctx) {
    const ctx = exitCanvas.ctx
    ctx.fillStyle = '#063d1f'
    ctx.fillRect(0, 0, 256, 96)
    ctx.fillStyle = '#3dff8a'
    ctx.font = 'bold 60px Arial, sans-serif'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.fillText('EXIT', 150, 50)
    ctx.beginPath()
    ctx.moveTo(30, 48)
    ctx.lineTo(62, 26)
    ctx.lineTo(62, 70)
    ctx.closePath()
    ctx.fill()
  }
  const exitSign = finish(exitCanvas.canvas, true)

  const all = [fabricBump, leatherBump, carpet, carpetBump, wallFabric, wood, wallWash, radial, contactShadow, exitSign]
  return {
    fabricBump,
    leatherBump,
    carpet,
    carpetBump,
    wallFabric,
    wood,
    wallWash,
    radial,
    contactShadow,
    exitSign,
    all,
  }
}

/* ------------------------------------------------------------------ */
/* Projector beam                                                      */
/* ------------------------------------------------------------------ */

/** Frustum-shaped volumetric beam from the projector port to the screen */
export function buildProjectorBeam(
  from: THREE.Vector3,
  screenCenter: THREE.Vector3,
  screenW: number,
  screenH: number,
) {
  const a = [
    new THREE.Vector3(from.x - 0.18, from.y - 0.1, from.z),
    new THREE.Vector3(from.x + 0.18, from.y - 0.1, from.z),
    new THREE.Vector3(from.x + 0.18, from.y + 0.1, from.z),
    new THREE.Vector3(from.x - 0.18, from.y + 0.1, from.z),
  ]
  const hw = screenW / 2
  const hh = screenH / 2
  const b = [
    new THREE.Vector3(screenCenter.x - hw, screenCenter.y - hh, screenCenter.z),
    new THREE.Vector3(screenCenter.x + hw, screenCenter.y - hh, screenCenter.z),
    new THREE.Vector3(screenCenter.x + hw, screenCenter.y + hh, screenCenter.z),
    new THREE.Vector3(screenCenter.x - hw, screenCenter.y + hh, screenCenter.z),
  ]
  const positions: number[] = []
  const along: number[] = []
  const across: number[] = []
  for (let i = 0; i < 4; i++) {
    const j = (i + 1) % 4
    const quad = [
      [a[i], 0, 0],
      [a[j], 0, 1],
      [b[j], 1, 1],
      [a[i], 0, 0],
      [b[j], 1, 1],
      [b[i], 1, 0],
    ] as const
    for (const [p, t, e] of quad) {
      positions.push(p.x, p.y, p.z)
      along.push(t)
      across.push(e)
    }
  }
  const geo = new THREE.BufferGeometry()
  geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
  geo.setAttribute('aAlong', new THREE.Float32BufferAttribute(along, 1))
  geo.setAttribute('aAcross', new THREE.Float32BufferAttribute(across, 1))

  const mat = new THREE.ShaderMaterial({
    uniforms: {
      uOpacity: { value: 0 },
      uColor: { value: new THREE.Color(0xdfe6ff) },
      uTime: { value: 0 },
    },
    vertexShader: /* glsl */ `
      attribute float aAlong;
      attribute float aAcross;
      varying float vAlong;
      varying float vAcross;
      void main() {
        vAlong = aAlong;
        vAcross = aAcross;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }
    `,
    fragmentShader: /* glsl */ `
      uniform float uOpacity;
      uniform vec3 uColor;
      uniform float uTime;
      varying float vAlong;
      varying float vAcross;
      void main() {
        float edge = pow(sin(vAcross * 3.14159), 1.4);
        float fade = mix(1.0, 0.22, vAlong);
        float shimmer = 0.82 + 0.18 * sin(vAlong * 38.0 - uTime * 2.4 + vAcross * 9.0);
        float a = uOpacity * edge * fade * shimmer;
        gl_FragColor = vec4(uColor * a, a);
      }
    `,
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide,
  })

  return { mesh: new THREE.Mesh(geo, mat), material: mat, start: a, end: b }
}
