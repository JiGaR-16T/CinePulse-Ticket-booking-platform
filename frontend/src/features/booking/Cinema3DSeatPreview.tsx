import { useEffect, useMemo, useRef, useState } from 'react'
import * as THREE from 'three'
import { CSS3DObject, CSS3DRenderer } from 'three/examples/jsm/renderers/CSS3DRenderer.js'
import { AppIcon } from '../../components/ui/AppIcon'
import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'
import type { SeatLayoutItemDto } from '../../types'
import {
  SEAT_KIND_SPEC,
  arcBend,
  buildProjectorBeam,
  buildRowLayout,
  classifySeatKind,
  createSeatMaterials,
  getSharedCinemaTextures,
  getSharedReclinerGeometry,
  getSharedStandardSeatGeometry,
  type SeatKind,
  type SeatVisualState,
} from './cinemaSceneKit'

const YOUTUBE_ID_PATTERN = /^[A-Za-z0-9_-]{11}$/

function extractYouTubeVideoId(raw: string | null | undefined): string | null {
  if (!raw) return null
  const trimmed = raw.trim()
  if (!trimmed) return null
  if (YOUTUBE_ID_PATTERN.test(trimmed)) return trimmed
  try {
    const url = new URL(trimmed)
    const host = url.hostname.toLowerCase()
    let id: string | null = null
    if (host === 'youtu.be' || host === 'www.youtu.be') {
      id = url.pathname.replace(/^\/+/, '').split('/')[0] ?? null
    } else if (host.endsWith('youtube.com') || host.endsWith('youtube-nocookie.com')) {
      if (url.pathname === '/watch') {
        id = url.searchParams.get('v')
      } else {
        const match = /^\/(?:embed|shorts|v)\/([A-Za-z0-9_-]{11})/.exec(url.pathname)
        id = match?.[1] ?? null
      }
    }
    return id && YOUTUBE_ID_PATTERN.test(id) ? id : null
  } catch {
    return null
  }
}

function computeAimAngles(from: THREE.Vector3, target: THREE.Vector3) {
  const dx = target.x - from.x
  const dy = target.y - from.y
  const dz = target.z - from.z
  const horiz = Math.hypot(dx, dz) || 0.001
  const yaw = Math.atan2(dx, -dz)
  const pitch = Math.atan2(dy, horiz)
  return { yaw, pitch }
}

function computeSeatRemark(
  seat: SeatLayoutItemDto,
  rowsOrder: readonly string[],
  maxColumn: number,
): { verdict: string; verdictTone: 'ideal' | 'caution' | 'warning'; distanceMeters: number } {
  const totalRows = Math.max(1, rowsOrder.length)
  const rowIdx = Math.max(0, rowsOrder.indexOf(seat.row))
  const rowRatio = totalRows > 1 ? rowIdx / (totalRows - 1) : 0.5
  const centerCol = (Math.max(1, maxColumn) + 1) / 2
  const halfCols = Math.max(1, (maxColumn - 1) / 2)
  const sideRatio = Math.abs(seat.column - centerCol) / halfCols
  const distanceMeters = 6.0 + rowRatio * 14.0

  if (rowRatio < 0.22) {
    return { verdict: 'Too close - neck strain', verdictTone: 'warning', distanceMeters }
  }
  if (rowRatio < 0.48) {
    if (sideRatio > 0.68) {
      return { verdict: 'Side angle - picture skewed', verdictTone: 'caution', distanceMeters }
    }
    return { verdict: 'Slightly close - immersive', verdictTone: 'caution', distanceMeters }
  }
  if (rowRatio <= 0.85) {
    if (sideRatio > 0.72) {
      return { verdict: 'Side angle - picture skewed', verdictTone: 'caution', distanceMeters }
    }
    return { verdict: 'Ideal view', verdictTone: 'ideal', distanceMeters }
  }
  if (sideRatio > 0.78) {
    return { verdict: 'Side angle - elevated view', verdictTone: 'caution', distanceMeters }
  }
  return { verdict: 'Ideal panoramic view', verdictTone: 'ideal', distanceMeters }
}

export interface Cinema3DSeatPreviewProps {
  movieTitle: string
  theaterName: string
  screenName: string
  formatCode: string
  seats: readonly SeatLayoutItemDto[]
  selectedIds: ReadonlySet<number>
  bestViewIds: ReadonlySet<number>
  activeSeat: SeatLayoutItemDto | null
  rowsOrder: string[]
  maxColumn: number
  posterUrl?: string | null
  backdropUrl?: string | null
  trailerUrl?: string | null
  trailerWatchUrl?: string | null
  onSelectSeat: (seat: SeatLayoutItemDto) => void
  onHoverSeat?: (seat: SeatLayoutItemDto | null) => void
  disabled?: boolean
}

interface SeatMeshRecord {
  seat: SeatLayoutItemDto
  kind: SeatKind
  group: THREE.Group
  /** Upholstered meshes whose material swaps with seat state */
  stateMeshes: THREE.Mesh[]
  /** Outer shell/frame mesh so hovering from behind also lights up green */
  frameMesh: THREE.Mesh
  cushionPivot: THREE.Group | null
  backPivot: THREE.Group | null
  footPivot: THREE.Group | null
  halo: THREE.Mesh
  pin: THREE.Mesh
  pinBaseY: number
  visual: SeatVisualState | null
  pos: THREE.Vector3
  angle: number
}

const FIRST_ROW_Z = -4.2

const lerp = THREE.MathUtils.lerp

export function Cinema3DSeatPreview({
  movieTitle,
  theaterName,
  screenName,
  formatCode,
  seats,
  selectedIds,
  bestViewIds,
  activeSeat,
  rowsOrder,
  maxColumn,
  posterUrl,
  backdropUrl,
  trailerUrl,
  trailerWatchUrl,
  onSelectSeat,
  onHoverSeat,
  disabled = false,
}: Cinema3DSeatPreviewProps) {
  const sectionRef = useRef<HTMLElement | null>(null)
  const mountRef = useRef<HTMLDivElement | null>(null)
  const cssMountRef = useRef<HTMLDivElement | null>(null)
  const iframeRef = useRef<HTMLIFrameElement | null>(null)

  const [webglSupported, setWebglSupported] = useState(true)
  const [hoveredSeat, setHoveredSeat] = useState<SeatLayoutItemDto | null>(null)
  const [isSeatedView, setIsSeatedView] = useState(false)
  const [houseLightsDim, setHouseLightsDim] = useState(true)
  const [isFullscreen, setIsFullscreen] = useState(false)
  const [soundOn, setSoundOn] = useState(false)
  const trailerPlaying = true

  const youtubeId = useMemo(
    () => extractYouTubeVideoId(trailerWatchUrl) ?? extractYouTubeVideoId(trailerUrl),
    [trailerWatchUrl, trailerUrl],
  )

  const callbacksRef = useRef({ onSelectSeat, onHoverSeat, disabled })
  useEffect(() => {
    callbacksRef.current = { onSelectSeat, onHoverSeat, disabled }
  }, [onSelectSeat, onHoverSeat, disabled])

  const activeSeatRef = useRef<SeatLayoutItemDto | null>(activeSeat)
  useEffect(() => {
    activeSeatRef.current = activeSeat
  }, [activeSeat])

  const stateRef = useRef({
    selectedIds,
    bestViewIds,
    trailerPlaying,
    houseLightsDim,
    seatStatusById: new Map<number, SeatLayoutItemDto['effectiveStatus']>(),
  })
  useEffect(() => {
    const statusMap = new Map<number, SeatLayoutItemDto['effectiveStatus']>()
    for (const s of seats) statusMap.set(s.seatId, s.effectiveStatus)
    stateRef.current = {
      selectedIds,
      bestViewIds,
      trailerPlaying,
      houseLightsDim,
      seatStatusById: statusMap,
    }
  }, [selectedIds, bestViewIds, trailerPlaying, houseLightsDim, seats])

  // Row layout: recliner rows get extra legroom, wider spacing and a taller step
  const auditorium = useMemo(
    () => buildRowLayout(seats, rowsOrder, maxColumn, FIRST_ROW_Z),
    [seats, rowsOrder, maxColumn],
  )

  const layoutKey = useMemo(
    () =>
      `${rowsOrder.join('|')}:${seats.length}:${maxColumn}:${auditorium.rows.map((r) => r.kind[0]).join('')}`,
    [rowsOrder, seats.length, maxColumn, auditorium],
  )

  const latestLayoutRef = useRef({
    seats,
    rowsOrder,
    maxColumn,
    auditorium,
    posterUrl,
    backdropUrl,
    movieTitle,
    formatCode,
  })
  useEffect(() => {
    latestLayoutRef.current = { seats, rowsOrder, maxColumn, auditorium, posterUrl, backdropUrl, movieTitle, formatCode }
  }, [seats, rowsOrder, maxColumn, auditorium, posterUrl, backdropUrl, movieTitle, formatCode])

  const lastRowZ = auditorium.lastZ
  const lastRowY = auditorium.lastY
  const screenAimPoint = useMemo(() => new THREE.Vector3(0, 4.15, -11.2), [])
  const overviewAimPoint = useMemo(() => new THREE.Vector3(0, 2.25, -7.2), [])

  const overviewEye = useMemo(
    () => new THREE.Vector3(0, lastRowY + 3.45, lastRowZ + 4.7),
    [lastRowY, lastRowZ],
  )

  const overviewAim = useMemo(
    () => computeAimAngles(overviewEye, overviewAimPoint),
    [overviewEye, overviewAimPoint],
  )

  const rigRef = useRef<{
    targetPos: THREE.Vector3
    targetYaw: number
    targetPitch: number
    currentYaw: number
    currentPitch: number
    keys: Set<string>
    roomHalfW: number
    minZ: number
    maxZ: number
    lastFlownSeatId: number | null
  }>({
    targetPos: overviewEye.clone(),
    targetYaw: overviewAim.yaw,
    targetPitch: overviewAim.pitch,
    currentYaw: overviewAim.yaw,
    currentPitch: overviewAim.pitch,
    keys: new Set(),
    roomHalfW: 11,
    minZ: -8.0,
    maxZ: lastRowZ + 4.0,
    lastFlownSeatId: null,
  })

  const seatPosMapRef = useRef<Map<number, { pos: THREE.Vector3; angle: number; kind: SeatKind }>>(new Map())

  const resetToOverview = () => {
    setIsSeatedView(false)
    rigRef.current.lastFlownSeatId = null
    rigRef.current.targetPos.copy(overviewEye)
    rigRef.current.targetYaw = overviewAim.yaw
    rigRef.current.targetPitch = overviewAim.pitch
  }

  const moveCameraBy = (forward: number, strafe: number) => {
    const rig = rigRef.current
    const forwardVec = new THREE.Vector3(
      Math.sin(rig.currentYaw),
      0,
      -Math.cos(rig.currentYaw),
    ).normalize()
    const rightVec = new THREE.Vector3(
      Math.cos(rig.currentYaw),
      0,
      Math.sin(rig.currentYaw),
    ).normalize()

    rig.targetPos.addScaledVector(forwardVec, forward)
    rig.targetPos.addScaledVector(rightVec, strafe)
    rig.targetPos.x = THREE.MathUtils.clamp(rig.targetPos.x, -rig.roomHalfW + 1.2, rig.roomHalfW - 1.2)
    rig.targetPos.z = THREE.MathUtils.clamp(rig.targetPos.z, rig.minZ, rig.maxZ)
    rig.targetPos.y = THREE.MathUtils.clamp(rig.targetPos.y, 1.35, lastRowY + 4.5)
  }

  const toggleSound = () => {
    const next = !soundOn
    setSoundOn(next)
    const win = iframeRef.current?.contentWindow
    if (win) {
      win.postMessage(
        JSON.stringify({ event: 'command', func: next ? 'unMute' : 'mute', args: [] }),
        '*',
      )
      if (next) {
        win.postMessage(JSON.stringify({ event: 'command', func: 'playVideo', args: [] }), '*')
      }
    }
  }

  const toggleFullscreen = async () => {
    const el = sectionRef.current
    if (!el) return
    try {
      if (!document.fullscreenElement) {
        await el.requestFullscreen()
      } else {
        await document.exitFullscreen()
      }
    } catch {
      // Ignore fullscreen denial
    }
  }

  useEffect(() => {
    const onFsChange = () => {
      setIsFullscreen(Boolean(document.fullscreenElement))
    }
    document.addEventListener('fullscreenchange', onFsChange)
    return () => document.removeEventListener('fullscreenchange', onFsChange)
  }, [])

  const flyToSeat = (seat: SeatLayoutItemDto) => {
    const entry = seatPosMapRef.current.get(seat.seatId)
    if (!entry) return false
    rigRef.current.lastFlownSeatId = seat.seatId
    setIsSeatedView(true)
    // Eye height depends on the seat: you sit lower and further back in a recliner
    const spec = SEAT_KIND_SPEC[entry.kind]
    const seatEye = new THREE.Vector3(entry.pos.x, entry.pos.y + spec.eyeY, entry.pos.z + spec.eyeZ)
    const aim = computeAimAngles(seatEye, screenAimPoint)
    rigRef.current.targetPos.copy(seatEye)
    rigRef.current.targetYaw = aim.yaw
    rigRef.current.targetPitch = aim.pitch
    return true
  }

  // Smoothly fly camera to the selected seat ONLY when the selected seatId actually changes
  const activeSeatId = activeSeat?.seatId ?? null
  useEffect(() => {
    if (!activeSeatId) {
      if (rigRef.current.lastFlownSeatId !== null) {
        resetToOverview()
      }
      return
    }
    if (rigRef.current.lastFlownSeatId === activeSeatId) return
    if (activeSeatRef.current) {
      flyToSeat(activeSeatRef.current)
    }
  }, [activeSeatId, screenAimPoint])

  // Keyboard navigation (WASD / Arrow keys / Escape)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement | null)?.tagName
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return
      const key = e.key.toLowerCase()
      if (['w', 'a', 's', 'd', 'arrowup', 'arrowdown', 'arrowleft', 'arrowright'].includes(key)) {
        rigRef.current.keys.add(key)
      } else if (key === 'escape' && !document.fullscreenElement) {
        resetToOverview()
      }
    }
    const onKeyUp = (e: KeyboardEvent) => {
      rigRef.current.keys.delete(e.key.toLowerCase())
    }
    window.addEventListener('keydown', onKeyDown)
    window.addEventListener('keyup', onKeyUp)
    return () => {
      window.removeEventListener('keydown', onKeyDown)
      window.removeEventListener('keyup', onKeyUp)
    }
  }, [overviewEye, overviewAim])

  // Main Three.js scene setup
  useEffect(() => {
    const container = mountRef.current
    if (!container) return

    let renderer: THREE.WebGLRenderer
    try {
      renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: 'high-performance' })
    } catch {
      queueMicrotask(() => setWebglSupported(false))
      return
    }

    const width = Math.max(300, container.clientWidth)
    const height = Math.max(300, container.clientHeight)
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
    renderer.setSize(width, height)
    renderer.outputColorSpace = THREE.SRGBColorSpace
    renderer.toneMapping = THREE.ACESFilmicToneMapping
    renderer.toneMappingExposure = 1.1
    container.innerHTML = ''
    container.appendChild(renderer.domElement)

    const {
      seats: initSeats,
      rowsOrder: initRows,
      maxColumn: initMaxColumn,
      auditorium: aud,
      posterUrl: initPosterUrl,
      backdropUrl: initBackdropUrl,
      movieTitle: initMovieTitle,
      formatCode: initFormatCode,
    } = latestLayoutRef.current

    const scene = new THREE.Scene()
    const fogDim = new THREE.Color(0x010102)
    const fogBright = new THREE.Color(0x15100d)
    scene.background = fogDim.clone()
    const fog = new THREE.FogExp2(fogDim.getHex(), 0.022)
    scene.fog = fog

    const tex = getSharedCinemaTextures()

    // True 3D CSS renderer so the YouTube trailer stays fixed on the 3D front screen wall
    const cssScene = new THREE.Scene()
    const cssRenderer = new CSS3DRenderer()
    cssRenderer.setSize(width, height)
    cssRenderer.domElement.style.position = 'absolute'
    cssRenderer.domElement.style.inset = '0'
    cssRenderer.domElement.style.pointerEvents = 'none'
    cssRenderer.domElement.style.overflow = 'hidden'
    const cssContainer = cssMountRef.current
    if (cssContainer) {
      cssContainer.innerHTML = ''
      cssContainer.appendChild(cssRenderer.domElement)
    }

    const camera = new THREE.PerspectiveCamera(62, width / height, 0.1, 140)
    camera.position.copy(overviewEye)
    rigRef.current.targetPos.copy(overviewEye)
    rigRef.current.targetYaw = overviewAim.yaw
    rigRef.current.targetPitch = overviewAim.pitch
    rigRef.current.currentYaw = overviewAim.yaw
    rigRef.current.currentPitch = overviewAim.pitch
    const currentCamPos = camera.position.clone()

    /* ---------------------------- Room shell ---------------------------- */
    const roomWidth = Math.max(16, aud.maxHalfWidth * 2 + 4.6)
    const halfW = roomWidth / 2
    const lastRow = aud.rows[aud.rows.length - 1]
    const roomBackZ = aud.lastZ + (lastRow ? lastRow.depth / 2 : 0.6) + 5.6
    const roomFrontZ = -12.4
    const roomLength = roomBackZ - roomFrontZ
    const roomCenterZ = (roomBackZ + roomFrontZ) / 2
    const ceilingY = 10.6

    rigRef.current.roomHalfW = halfW
    rigRef.current.minZ = -8.0
    rigRef.current.maxZ = roomBackZ - 1.2

    const floorYAt = (x: number, z: number) => {
      let y = 0
      for (const r of aud.rows) {
        if (z >= r.z - r.depth / 2 - arcBend(x, r.arcRadius)) y = r.y
      }
      return y
    }

    const floorCarpet = tex.carpet.clone()
    floorCarpet.repeat.set(roomWidth / 2.2, roomLength / 2.2)
    floorCarpet.needsUpdate = true
    tex.all.push(floorCarpet)
    const floorMat = new THREE.MeshStandardMaterial({
      map: floorCarpet,
      bumpMap: tex.carpetBump,
      bumpScale: 0.8,
      roughness: 0.96,
      metalness: 0,
    })
    const wallMat = new THREE.MeshStandardMaterial({ map: tex.wallFabric, roughness: 0.95, metalness: 0 })
    const panelMat = new THREE.MeshStandardMaterial({
      map: tex.wallFabric,
      color: 0xd8cfc8,
      roughness: 0.9,
      bumpMap: tex.fabricBump,
      bumpScale: 0.6,
    })
    const woodMat = new THREE.MeshStandardMaterial({ map: tex.wood, roughness: 0.55, metalness: 0.05 })
    const blackVelvet = new THREE.MeshStandardMaterial({ color: 0x060607, roughness: 1, metalness: 0 })
    const ceilingMat = new THREE.MeshStandardMaterial({ color: 0x0c0b0d, roughness: 0.95 })
    const brushedMetal = new THREE.MeshStandardMaterial({ color: 0x8d8780, metalness: 0.9, roughness: 0.35 })

    const baseFloor = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomLength), floorMat)
    baseFloor.rotation.x = -Math.PI / 2
    baseFloor.position.set(0, -0.05, roomCenterZ)
    scene.add(baseFloor)

    const wallH = ceilingY + 0.4
    const leftWall = new THREE.Mesh(new THREE.PlaneGeometry(roomLength, wallH), wallMat)
    leftWall.rotation.y = Math.PI / 2
    leftWall.position.set(-halfW, wallH / 2 - 0.2, roomCenterZ)
    scene.add(leftWall)

    const rightWall = new THREE.Mesh(new THREE.PlaneGeometry(roomLength, wallH), wallMat)
    rightWall.rotation.y = -Math.PI / 2
    rightWall.position.set(halfW, wallH / 2 - 0.2, roomCenterZ)
    scene.add(rightWall)

    const backWall = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, wallH), wallMat)
    backWall.rotation.y = Math.PI
    backWall.position.set(0, wallH / 2 - 0.2, roomBackZ)
    scene.add(backWall)

    const frontWall = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, wallH), blackVelvet)
    frontWall.position.set(0, wallH / 2 - 0.2, roomFrontZ)
    scene.add(frontWall)

    const ceiling = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomLength), ceilingMat)
    ceiling.rotation.x = Math.PI / 2
    ceiling.position.set(0, ceilingY, roomCenterZ)
    scene.add(ceiling)

    /* -------------------- Curved stadium tiers (risers) -------------------- */
    const riserCarpet = tex.carpet.clone()
    riserCarpet.repeat.set(0.45, 0.45)
    riserCarpet.needsUpdate = true
    tex.all.push(riserCarpet)
    const riserMat = new THREE.MeshStandardMaterial({
      map: riserCarpet,
      bumpMap: tex.carpetBump,
      bumpScale: 0.8,
      roughness: 0.96,
    })
    const nosingMat = new THREE.MeshStandardMaterial({ color: 0x5b4a3a, metalness: 0.7, roughness: 0.4 })
    const stepLedMat = new THREE.MeshBasicMaterial({ color: 0xffb347, toneMapped: false })
    const ledSpillMat = new THREE.MeshBasicMaterial({
      map: tex.radial,
      color: 0xff9a3c,
      transparent: true,
      opacity: 0.35,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    })

    const riserHalf = halfW - 0.01
    const bandGeometry = (front: (x: number) => number, back: (x: number) => number, h: number, topY: number) => {
      const shape = new THREE.Shape()
      const N = 28
      for (let i = 0; i <= N; i++) {
        const x = -riserHalf + (2 * riserHalf * i) / N
        if (i === 0) shape.moveTo(x, front(x))
        else shape.lineTo(x, front(x))
      }
      for (let i = N; i >= 0; i--) {
        const x = -riserHalf + (2 * riserHalf * i) / N
        shape.lineTo(x, back(x))
      }
      shape.closePath()
      const g = new THREE.ExtrudeGeometry(shape, { depth: h, bevelEnabled: false, curveSegments: 1 })
      g.rotateX(Math.PI / 2)
      g.translate(0, topY, 0)
      return g
    }

    const aisleX = Math.min(halfW - 0.7, aud.maxHalfWidth + 0.95)
    const ledGeo = new THREE.BoxGeometry(0.75, 0.028, 0.02)
    const ledSpillGeo = new THREE.PlaneGeometry(1.1, 0.55)
    ledSpillGeo.rotateX(-Math.PI / 2)

    aud.rows.forEach((r, idx) => {
      const front = (x: number) => r.z - r.depth / 2 - arcBend(x, r.arcRadius)
      const back = (x: number) => r.z + r.depth / 2 - arcBend(x, r.arcRadius)
      const riser = new THREE.Mesh(bandGeometry(front, back, r.y + 0.2, r.y), riserMat)
      scene.add(riser)

      if (idx > 0) {
        const nosing = new THREE.Mesh(
          bandGeometry(front, (x) => front(x) + 0.05, 0.03, r.y + 0.012),
          nosingMat,
        )
        scene.add(nosing)
      }

      // Aisle step lights on every riser face + their warm spill on the tread below
      const lowerY = idx > 0 ? aud.rows[idx - 1].y : -0.05
      for (const side of [-1, 1]) {
        const ax = side * aisleX
        const fz = front(ax)
        const led = new THREE.Mesh(ledGeo, stepLedMat)
        led.position.set(ax, Math.max(lowerY + 0.06, r.y - 0.07), fz - 0.012)
        led.rotation.y = Math.atan(ax / r.arcRadius)
        scene.add(led)
        const spill = new THREE.Mesh(ledSpillGeo, ledSpillMat)
        spill.position.set(ax, lowerY + 0.008, fz - 0.3)
        spill.rotation.y = led.rotation.y
        scene.add(spill)
      }
    })

    // Back cross-aisle platform behind the last row
    if (lastRow) {
      const platform = new THREE.Mesh(
        bandGeometry(
          (x) => lastRow.z + lastRow.depth / 2 - arcBend(x, lastRow.arcRadius),
          () => roomBackZ + 0.05,
          lastRow.y + 0.2,
          lastRow.y,
        ),
        riserMat,
      )
      scene.add(platform)
    }

    // Wall handrails following the rake
    for (const side of [-1, 1]) {
      const rx = side * (halfW - 0.32)
      const pts = aud.rows.map((r) => new THREE.Vector3(rx, r.y + 0.9, r.z - arcBend(rx, r.arcRadius)))
      if (pts.length >= 2) {
        const rail = new THREE.Mesh(
          new THREE.TubeGeometry(new THREE.CatmullRomCurve3(pts), pts.length * 8, 0.025, 8, false),
          brushedMetal,
        )
        scene.add(rail)
        for (const p of pts) {
          const post = new THREE.Mesh(new THREE.CylinderGeometry(0.018, 0.018, 0.9, 8), brushedMetal)
          post.position.set(p.x, p.y - 0.45, p.z)
          scene.add(post)
        }
      }
    }

    /* ----------------- Acoustic wall panels + wall sconces ----------------- */
    const sconceLensMat = new THREE.MeshBasicMaterial({ color: 0xffd9a8, toneMapped: false })
    const sconceBodyMat = new THREE.MeshStandardMaterial({ color: 0x1c1712, metalness: 0.85, roughness: 0.35 })
    const coveMat = new THREE.MeshBasicMaterial({ color: 0xffb46b, toneMapped: false })
    const washMats: THREE.MeshBasicMaterial[] = []
    const makeWashMat = () => {
      const m = new THREE.MeshBasicMaterial({
        map: tex.wallWash,
        color: 0xffb877,
        transparent: true,
        opacity: 0.9,
        blending: THREE.AdditiveBlending,
        depthWrite: false,
      })
      washMats.push(m)
      return m
    }
    const washMat = makeWashMat()

    const sconceBodyGeo = new THREE.CylinderGeometry(0.065, 0.065, 0.46, 20)
    const sconcePlateGeo = new THREE.BoxGeometry(0.03, 0.56, 0.12)
    const lensGeo = new THREE.CircleGeometry(0.05, 20)

    /** Sconce fixture: local -X points to the wall it is mounted on. */
    const addSconce = (pos: THREE.Vector3, rotY: number, washW: number, washH: number) => {
      const g = new THREE.Group()
      g.position.copy(pos)
      g.rotation.y = rotY
      const body = new THREE.Mesh(sconceBodyGeo, sconceBodyMat)
      body.position.x = 0.02
      const plate = new THREE.Mesh(sconcePlateGeo, sconceBodyMat)
      plate.position.x = -0.06
      const lensTop = new THREE.Mesh(lensGeo, sconceLensMat)
      lensTop.rotation.x = -Math.PI / 2
      lensTop.position.set(0.02, 0.232, 0)
      const lensBot = new THREE.Mesh(lensGeo, sconceLensMat)
      lensBot.rotation.x = Math.PI / 2
      lensBot.position.set(0.02, -0.232, 0)
      // Wall-washer light cone painted onto the wall behind the fixture
      const wash = new THREE.Mesh(new THREE.PlaneGeometry(washW, washH), washMat)
      wash.rotation.y = Math.PI / 2
      wash.position.set(-0.07, 0, 0)
      g.add(body, plate, lensTop, lensBot, wash)
      scene.add(g)
    }

    const panelThickness = 0.12
    const bayLen = 3.0
    const bayStart = roomFrontZ + 1.6
    const bayCenters: number[] = []
    for (let z = bayStart + bayLen / 2; z <= roomBackZ - bayLen / 2 + 0.2; z += bayLen) bayCenters.push(z)
    const panelH = ceilingY - 1.2

    const wallLights: THREE.PointLight[] = []
    const midBayIdx = Math.floor(bayCenters.length / 2)

    bayCenters.forEach((bz, bi) => {
      for (const side of [-1, 1]) {
        const wallX = side * halfW
        const panel = new THREE.Mesh(new THREE.BoxGeometry(panelThickness, panelH, bayLen - 0.16), panelMat)
        panel.position.set(wallX - side * (panelThickness / 2), panelH / 2 + 0.6, bz)
        scene.add(panel)

        const fin = new THREE.Mesh(new THREE.BoxGeometry(0.2, ceilingY - 0.5, 0.1), woodMat)
        fin.position.set(wallX - side * 0.1, (ceilingY - 0.5) / 2 + 0.25, bz + bayLen / 2)
        scene.add(fin)

        const floorY = floorYAt(wallX - side * 0.5, bz)
        const sy = Math.max(3.2, floorY + 3.1)
        const sx = wallX - side * (panelThickness + 0.09)
        addSconce(new THREE.Vector3(sx, sy, bz), side < 0 ? 0 : Math.PI, 2.3, 5.4)

        if (bi === midBayIdx) {
          const pl = new THREE.PointLight(0xffb070, 0, 18, 1.5)
          pl.position.set(wallX - side * 0.9, sy, bz)
          scene.add(pl)
          wallLights.push(pl)
        }
      }
    })

    // LED cove strips running along the top of both side walls
    for (const side of [-1, 1]) {
      const cove = new THREE.Mesh(new THREE.BoxGeometry(0.05, 0.05, roomLength - 0.4), coveMat)
      cove.position.set(side * (halfW - 0.3), ceilingY - 0.55, roomCenterZ)
      scene.add(cove)
    }

    /* ------------------------------ Screen ------------------------------ */
    const screenW = Math.min(14.8, roomWidth - 3.6)
    const screenH = screenW * (9 / 16)
    const screenY = Math.max(4.75, 0.9 + screenH / 2)
    const screenZ = -11.2

    // Tall sconces flanking the screen on the black front wall
    for (const side of [-1, 1]) {
      addSconce(
        new THREE.Vector3(side * (screenW / 2 + 1.05), screenY - 0.2, roomFrontZ + 0.09),
        -Math.PI / 2,
        1.7,
        6.4,
      )
    }

    const stageMesh = new THREE.Mesh(
      new THREE.BoxGeometry(screenW + 2, 0.55, 2.4),
      new THREE.MeshStandardMaterial({ color: 0x0b0b0d, roughness: 0.85 }),
    )
    stageMesh.position.set(0, 0.22, -10.5)
    scene.add(stageMesh)
    const stageLed = new THREE.Mesh(new THREE.BoxGeometry(screenW + 2, 0.025, 0.02), stepLedMat)
    stageLed.position.set(0, 0.42, -9.29)
    scene.add(stageLed)

    const screenCanvas = document.createElement('canvas')
    screenCanvas.width = 1280
    screenCanvas.height = 720
    const screenCtx = screenCanvas.getContext('2d')
    const screenTexture = new THREE.CanvasTexture(screenCanvas)
    screenTexture.colorSpace = THREE.SRGBColorSpace

    // Average colour of the poster drives the light the screen throws onto the seats
    const screenTint = new THREE.Color(0xc9d4ff)
    let loadedBgImg: HTMLImageElement | null = null
    const imgSrc = initBackdropUrl || initPosterUrl
    if (imgSrc) {
      const img = new Image()
      img.crossOrigin = 'anonymous'
      img.onload = () => {
        loadedBgImg = img
        try {
          const c = document.createElement('canvas')
          c.width = 8
          c.height = 8
          const cx = c.getContext('2d')
          if (cx) {
            cx.drawImage(img, 0, 0, 8, 8)
            const d = cx.getImageData(0, 0, 8, 8).data
            let r = 0
            let g = 0
            let b = 0
            for (let i = 0; i < d.length; i += 4) {
              r += d[i]
              g += d[i + 1]
              b += d[i + 2]
            }
            const n = d.length / 4
            screenTint.setRGB(r / n / 255, g / n / 255, b / n / 255, THREE.SRGBColorSpace)
            screenTint.lerp(new THREE.Color(0xffffff), 0.45)
          }
        } catch {
          // Cross-origin image: keep default cool projector tint
        }
      }
      img.src = imgSrc
    }

    const screenGeo = new THREE.PlaneGeometry(screenW, screenH, 36, 1)
    const posAttr = screenGeo.attributes.position
    for (let i = 0; i < posAttr.count; i++) {
      const vx = posAttr.getX(i)
      posAttr.setZ(i, vx * vx * 0.011)
    }
    screenGeo.computeVertexNormals()
    const screenMat = new THREE.MeshBasicMaterial({ map: screenTexture, toneMapped: false })
    const screenMesh = new THREE.Mesh(screenGeo, screenMat)
    screenMesh.position.set(0, screenY, screenZ)
    scene.add(screenMesh)

    // Light spill glowing around the screen onto the black front wall
    const screenHaloMat = new THREE.MeshBasicMaterial({
      map: tex.radial,
      color: 0xbfcfff,
      transparent: true,
      opacity: 0.2,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    })
    const screenHalo = new THREE.Mesh(new THREE.PlaneGeometry(screenW * 1.55, screenH * 1.7), screenHaloMat)
    screenHalo.position.set(0, screenY, roomFrontZ + 0.04)
    scene.add(screenHalo)

    // Black velvet masking around the screen
    const edgeZ = screenZ + (screenW / 2) ** 2 * 0.011 + 0.02
    const topMask = new THREE.Mesh(new THREE.BoxGeometry(screenW + 1.4, 0.5, 0.3), blackVelvet)
    topMask.position.set(0, screenY + screenH / 2 + 0.25, edgeZ)
    const botMask = new THREE.Mesh(new THREE.BoxGeometry(screenW + 1.4, 0.3, 0.3), blackVelvet)
    botMask.position.set(0, screenY - screenH / 2 - 0.15, edgeZ)
    const leftMask = new THREE.Mesh(new THREE.BoxGeometry(0.5, screenH + 0.8, 0.3), blackVelvet)
    leftMask.position.set(-(screenW / 2 + 0.25), screenY, edgeZ)
    const rightMask = leftMask.clone()
    rightMask.position.x = screenW / 2 + 0.25
    scene.add(topMask, botMask, leftMask, rightMask)

    // Mount the YouTube iframe as a true CSS3DObject locked to the 3D screen's exact world position & size
    let cssWrapperEl: HTMLDivElement | null = null
    let washOverlayEl: HTMLDivElement | null = null
    if (youtubeId && cssContainer) {
      const wrapper = document.createElement('div')
      wrapper.style.width = '1280px'
      wrapper.style.height = '720px'
      wrapper.style.background = '#000'
      wrapper.style.pointerEvents = 'none'
      wrapper.style.overflow = 'hidden'
      wrapper.style.position = 'relative'

      const iframe = document.createElement('iframe')
      iframe.title = `${initMovieTitle} Trailer`
      iframe.src = `https://www.youtube.com/embed/${youtubeId}?autoplay=1&mute=1&enablejsapi=1&controls=0&disablekb=1&fs=0&iv_load_policy=3&modestbranding=1&rel=0&loop=1&playlist=${youtubeId}&playsinline=1`
      iframe.allow = 'autoplay; encrypted-media'
      iframe.tabIndex = -1
      iframe.style.width = '100%'
      iframe.style.height = '100%'
      iframe.style.border = '0'
      iframe.style.pointerEvents = 'none'
      wrapper.appendChild(iframe)

      // House lights wash out the projected picture, just like a real auditorium
      const overlay = document.createElement('div')
      overlay.style.position = 'absolute'
      overlay.style.inset = '0'
      overlay.style.background = 'rgb(236,226,212)'
      overlay.style.opacity = '0'
      overlay.style.pointerEvents = 'none'
      wrapper.appendChild(overlay)
      washOverlayEl = overlay

      iframeRef.current = iframe
      cssWrapperEl = wrapper

      const cssScreenObj = new CSS3DObject(wrapper)
      cssScreenObj.position.set(0, screenY, screenZ + 0.65)
      const scale = screenW / 1280
      cssScreenObj.scale.set(scale, scale, scale)
      cssScene.add(cssScreenObj)
    }

    /* ------------------- Projector booth, beam and dust ------------------- */
    const projY = Math.min(ceilingY - 1.3, aud.lastY + 4.6)
    const projector = new THREE.Vector3(0, projY, roomBackZ - 0.06)
    const portMat = new THREE.MeshBasicMaterial({ color: 0xdfe8ff, toneMapped: false })
    const port = new THREE.Mesh(new THREE.PlaneGeometry(0.7, 0.38), portMat)
    port.rotation.y = Math.PI
    port.position.set(0, projY, roomBackZ - 0.02)
    const portFrame = new THREE.Mesh(new THREE.BoxGeometry(1.0, 0.62, 0.06), blackVelvet)
    portFrame.position.set(0, projY, roomBackZ - 0.01)
    scene.add(portFrame, port)
    const portSide = new THREE.Mesh(new THREE.PlaneGeometry(0.5, 0.3), portMat)
    portSide.rotation.y = Math.PI
    portSide.position.set(1.6, projY + 0.1, roomBackZ - 0.02)
    scene.add(portSide)

    const beam = buildProjectorBeam(projector, new THREE.Vector3(0, screenY, screenZ + 0.66), screenW, screenH)
    beam.mesh.frustumCulled = false
    scene.add(beam.mesh)

    const dustCount = 520
    const dustBase = new Float32Array(dustCount * 3)
    const dustPos = new Float32Array(dustCount * 3)
    const dustPhase = new Float32Array(dustCount)
    {
      const p0 = new THREE.Vector3()
      const p1 = new THREE.Vector3()
      for (let i = 0; i < dustCount; i++) {
        const t = 0.05 + Math.random() * 0.85
        const u = 0.1 + Math.random() * 0.8
        const v = 0.1 + Math.random() * 0.8
        const s = beam.start
        const e = beam.end
        p0.copy(s[0]).lerp(s[1], u).lerp(new THREE.Vector3().copy(s[3]).lerp(s[2], u), v)
        p1.copy(e[0]).lerp(e[1], u).lerp(new THREE.Vector3().copy(e[3]).lerp(e[2], u), v)
        p0.lerp(p1, t)
        dustBase.set([p0.x, p0.y, p0.z], i * 3)
        dustPhase[i] = Math.random() * Math.PI * 2
      }
      dustPos.set(dustBase)
    }
    const dustGeo = new THREE.BufferGeometry()
    dustGeo.setAttribute('position', new THREE.BufferAttribute(dustPos, 3))
    const dustMat = new THREE.PointsMaterial({
      size: 0.035,
      map: tex.radial,
      color: 0xeef2ff,
      transparent: true,
      opacity: 0,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
    })
    const dust = new THREE.Points(dustGeo, dustMat)
    dust.frustumCulled = false
    scene.add(dust)

    /* ------------------------- Ceiling downlights ------------------------- */
    const downlightGeo = new THREE.CircleGeometry(0.13, 20)
    downlightGeo.rotateX(Math.PI / 2)
    const downlightMat = new THREE.MeshBasicMaterial({ color: 0xfff1dc, toneMapped: false })
    const dlPositions: THREE.Vector3[] = []
    for (let z = roomFrontZ + 3.5; z < roomBackZ - 0.8; z += 2.6) {
      for (let x = -halfW + 1.6; x <= halfW - 1.6 + 0.01; x += 2.4) dlPositions.push(new THREE.Vector3(x, ceilingY - 0.01, z))
    }
    const downlights = new THREE.InstancedMesh(downlightGeo, downlightMat, Math.max(1, dlPositions.length))
    const tmpM = new THREE.Matrix4()
    dlPositions.forEach((p, i) => {
      tmpM.makeTranslation(p.x, p.y, p.z)
      downlights.setMatrixAt(i, tmpM)
    })
    downlights.count = dlPositions.length
    downlights.instanceMatrix.needsUpdate = true
    scene.add(downlights)

    /* ----------------------------- Exit signs ----------------------------- */
    const exitMat = new THREE.MeshBasicMaterial({ map: tex.exitSign, toneMapped: false })
    const exitGlowMat = new THREE.MeshBasicMaterial({
      map: tex.radial,
      color: 0x1fff7a,
      transparent: true,
      opacity: 0.22,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    })
    const exitGeo = new THREE.PlaneGeometry(0.8, 0.3)
    const exitGlowGeo = new THREE.PlaneGeometry(1.8, 1.0)
    const addExit = (pos: THREE.Vector3, rotY: number) => {
      const s = new THREE.Mesh(exitGeo, exitMat)
      s.position.copy(pos)
      s.rotation.y = rotY
      const glow = new THREE.Mesh(exitGlowGeo, exitGlowMat)
      glow.position.copy(pos)
      glow.rotation.y = rotY
      glow.translateZ(-0.005)
      scene.add(glow, s)
    }
    addExit(new THREE.Vector3(-halfW + 0.03, 3.0, roomFrontZ + 1.0), Math.PI / 2)
    addExit(new THREE.Vector3(halfW - 0.03, 3.0, roomFrontZ + 1.0), -Math.PI / 2)
    addExit(new THREE.Vector3(-halfW + 1.3, aud.lastY + 2.7, roomBackZ - 0.03), Math.PI)
    addExit(new THREE.Vector3(halfW - 1.3, aud.lastY + 2.7, roomBackZ - 0.03), Math.PI)

    /* ------------------------------- Lights ------------------------------- */
    const hemi = new THREE.HemisphereLight(0xffe2c4, 0x1a0d0a, 0.7)
    scene.add(hemi)

    const houseKey = new THREE.DirectionalLight(0xffd7ad, 1.0)
    houseKey.position.set(2, 14, 6)
    scene.add(houseKey)

    const houseSpots: THREE.SpotLight[] = []
    const midSpotZ = (FIRST_ROW_Z + aud.lastZ) / 2
    for (const x of [-halfW * 0.38, halfW * 0.38]) {
      const s = new THREE.SpotLight(0xffd3a3, 0, 0, 0.92, 0.85, 1.5)
      s.position.set(x, ceilingY - 0.1, midSpotZ)
      s.target.position.set(x * 0.7, 0, midSpotZ)
      scene.add(s, s.target)
      houseSpots.push(s)
    }

    // The projected picture lights the room from the screen wall
    const screenFillLight = new THREE.DirectionalLight(0xc9d4ff, 0.45)
    screenFillLight.position.set(0, screenY, screenZ + 0.7)
    scene.add(screenFillLight)

    const screenBounceLight = new THREE.PointLight(0xc9d4ff, 14, 38, 1.4)
    screenBounceLight.position.set(0, 3.8, -8.0)
    scene.add(screenBounceLight)

    /* ------------------------------- Seats ------------------------------- */
    const seatMats = createSeatMaterials(tex.fabricBump, tex.leatherBump)
    const geoStandard = getSharedStandardSeatGeometry(false)
    const geoPremium = getSharedStandardSeatGeometry(true)
    const geoRecliner = getSharedReclinerGeometry()

    const frameMat = new THREE.MeshStandardMaterial({ color: 0x141416, roughness: 0.5, metalness: 0.25 })
    const armPadMat = new THREE.MeshStandardMaterial({ color: 0x1b1515, roughness: 0.45, metalness: 0.05 })
    const reclinerFrameMat = new THREE.MeshStandardMaterial({ color: 0x0c0c0e, roughness: 0.55, metalness: 0.2 })
    const hoverFrameMat = new THREE.MeshStandardMaterial({
      color: 0x10b981,
      emissive: 0x059669,
      emissiveIntensity: 0.9,
      roughness: 0.45,
      metalness: 0.15,
    })
    const chromeMat = new THREE.MeshStandardMaterial({ color: 0xd6d8dc, metalness: 1, roughness: 0.22 })
    const contactShadowMat = new THREE.MeshBasicMaterial({
      map: tex.contactShadow,
      color: 0x000000,
      transparent: true,
      opacity: 0.9,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -2,
      polygonOffsetUnits: -2,
    })
    const shadowGeos: Record<SeatKind, THREE.PlaneGeometry> = {
      standard: new THREE.PlaneGeometry(...geoStandard.shadowSize),
      premium: new THREE.PlaneGeometry(...geoPremium.shadowSize),
      recliner: new THREE.PlaneGeometry(...geoRecliner.shadowSize),
    }
    Object.values(shadowGeos).forEach((g) => g.rotateX(-Math.PI / 2))

    const haloMat = new THREE.MeshBasicMaterial({
      map: tex.radial,
      color: 0xff3a64,
      transparent: true,
      opacity: 0.6,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    })
    const haloGeo = new THREE.PlaneGeometry(1.5, 1.5)
    haloGeo.rotateX(-Math.PI / 2)
    const pinMat = new THREE.MeshBasicMaterial({ color: 0xff4d73, toneMapped: false })
    const pinGeo = new THREE.ConeGeometry(0.08, 0.22, 16)
    pinGeo.rotateX(Math.PI)

    const seatRecords: SeatMeshRecord[] = []
    const pickableMeshes: THREE.Object3D[] = []
    const meshToRecord = new Map<THREE.Object3D, SeatMeshRecord>()
    const posMap = new Map<number, { pos: THREE.Vector3; angle: number; kind: SeatKind }>()
    const centerCol = (Math.max(1, initMaxColumn) + 1) / 2

    for (const seat of initSeats) {
      const rowL = aud.byRow.get(seat.row) ?? aud.rows[0]
      if (!rowL) continue
      const kind = classifySeatKind(seat.categoryName)
      const x = (seat.column - centerCol) * rowL.gapX
      const y = rowL.y
      const z = rowL.z - arcBend(x, rowL.arcRadius)
      const angle = Math.atan(x / rowL.arcRadius)

      const seatGroup = new THREE.Group()
      seatGroup.position.set(x, y, z)
      seatGroup.rotation.y = angle
      const baseMat = seatMats[kind].available
      const stateMeshes: THREE.Mesh[] = []
      const hitMeshes: THREE.Mesh[] = []
      let frameMesh: THREE.Mesh
      let cushionPivot: THREE.Group | null = null
      let backPivot: THREE.Group | null = null
      let footPivot: THREE.Group | null = null

      if (kind === 'recliner') {
        const g = geoRecliner
        const body = new THREE.Mesh(g.upholstery, baseMat)
        backPivot = new THREE.Group()
        backPivot.position.copy(g.backPivot)
        backPivot.rotation.x = 0.14
        const back = new THREE.Mesh(g.back, baseMat)
        backPivot.add(back)
        footPivot = new THREE.Group()
        footPivot.position.copy(g.footPivot)
        const foot = new THREE.Mesh(g.footrest, baseMat)
        footPivot.add(foot)
        const frame = new THREE.Mesh(g.frame, reclinerFrameMat)
        frameMesh = frame
        const metal = new THREE.Mesh(g.metal, chromeMat)
        seatGroup.add(body, backPivot, footPivot, frame, metal)
        stateMeshes.push(body, back, foot)
        hitMeshes.push(body, back, foot, frame)
      } else {
        const g = kind === 'premium' ? geoPremium : geoStandard
        const back = new THREE.Mesh(g.upholstery, baseMat)
        cushionPivot = new THREE.Group()
        cushionPivot.position.copy(g.cushionPivot)
        cushionPivot.rotation.x = 1.15
        const cushion = new THREE.Mesh(g.cushion, baseMat)
        cushionPivot.add(cushion)
        const frame = new THREE.Mesh(g.frame, frameMat)
        frameMesh = frame
        const pads = new THREE.Mesh(g.armPads, armPadMat)
        const metal = new THREE.Mesh(g.metal, chromeMat)
        seatGroup.add(back, cushionPivot, frame, pads, metal)
        stateMeshes.push(back, cushion)
        hitMeshes.push(back, cushion, frame, pads)
      }

      const shadow = new THREE.Mesh(shadowGeos[kind], contactShadowMat)
      shadow.position.set(0, 0.004, kind === 'recliner' ? 0.02 : 0.05)
      shadow.renderOrder = 1
      seatGroup.add(shadow)

      const halo = new THREE.Mesh(haloGeo, haloMat)
      halo.position.set(0, 0.012, -0.1)
      halo.visible = false
      halo.renderOrder = 2
      const pinBaseY = kind === 'recliner' ? 1.95 : 1.85
      const pin = new THREE.Mesh(pinGeo, pinMat)
      pin.position.set(0, pinBaseY, 0.1)
      pin.visible = false
      seatGroup.add(halo, pin)
      scene.add(seatGroup)

      const record: SeatMeshRecord = {
        seat,
        kind,
        group: seatGroup,
        stateMeshes,
        frameMesh,
        cushionPivot,
        backPivot,
        footPivot,
        halo,
        pin,
        pinBaseY,
        visual: null,
        pos: new THREE.Vector3(x, y, z),
        angle,
      }
      seatRecords.push(record)
      posMap.set(seat.seatId, { pos: record.pos, angle, kind })
      for (const child of hitMeshes) {
        pickableMeshes.push(child)
        meshToRecord.set(child, record)
      }
    }
    seatPosMapRef.current = posMap
    void initRows

    // If a seat is already selected when the 3D scene finishes initializing, fly directly into that seat's POV
    if (activeSeatRef.current) {
      flyToSeat(activeSeatRef.current)
    }

    // Smooth, stable pointer interaction (no snap-back!)
    const raycaster = new THREE.Raycaster()
    const pointer = new THREE.Vector2(-99, -99)
    let isDragging = false
    let dragMoved = false
    let lastX = 0
    let lastY = 0
    let currentHovered: SeatMeshRecord | null = null

    const updatePointer = (clientX: number, clientY: number) => {
      const rect = renderer.domElement.getBoundingClientRect()
      pointer.x = ((clientX - rect.left) / rect.width) * 2 - 1
      pointer.y = -((clientY - rect.top) / rect.height) * 2 + 1
    }

    const pickSeatAtPointer = (): SeatMeshRecord | null => {
      raycaster.setFromCamera(pointer, camera)
      const hits = raycaster.intersectObjects(pickableMeshes, false)
      const seatedId = rigRef.current.lastFlownSeatId
      for (const hit of hits) {
        const rec = meshToRecord.get(hit.object)
        if (rec && rec.seat.seatId !== seatedId) {
          return rec
        }
      }
      return null
    }

    const onPointerDown = (e: PointerEvent) => {
      updatePointer(e.clientX, e.clientY)
      isDragging = true
      dragMoved = false
      lastX = e.clientX
      lastY = e.clientY
    }

    const onPointerMove = (e: PointerEvent) => {
      updatePointer(e.clientX, e.clientY)
      if (isDragging) {
        const dx = e.clientX - lastX
        const dy = e.clientY - lastY
        if (Math.abs(dx) > 5 || Math.abs(dy) > 5) {
          dragMoved = true
        }
        rigRef.current.targetYaw = THREE.MathUtils.clamp(
          rigRef.current.targetYaw - dx * 0.0028,
          -Math.PI * 0.75,
          Math.PI * 0.75,
        )
        rigRef.current.targetPitch = THREE.MathUtils.clamp(
          rigRef.current.targetPitch + dy * 0.0024,
          -0.65,
          0.65,
        )
        lastX = e.clientX
        lastY = e.clientY
      }
    }

    const onPointerUp = (e: PointerEvent) => {
      if (!isDragging) return
      isDragging = false
      if (!dragMoved && !callbacksRef.current.disabled) {
        updatePointer(e.clientX, e.clientY)
        const tapped = pickSeatAtPointer() ?? currentHovered
        if (tapped && tapped.seat.effectiveStatus === 'AVAILABLE') {
          callbacksRef.current.onSelectSeat(tapped.seat)
        }
      }
    }

    const onWheel = (e: WheelEvent) => {
      e.preventDefault()
      const delta = -Math.sign(e.deltaY) * 0.9
      moveCameraBy(delta, 0)
    }

    const onPointerLeave = () => {
      isDragging = false
      currentHovered = null
      setHoveredSeat(null)
      callbacksRef.current.onHoverSeat?.(null)
      renderer.domElement.style.cursor = 'grab'
    }

    renderer.domElement.style.cursor = 'grab'
    renderer.domElement.style.touchAction = 'none'
    renderer.domElement.addEventListener('pointerdown', onPointerDown)
    renderer.domElement.addEventListener('pointermove', onPointerMove)
    renderer.domElement.addEventListener('wheel', onWheel, { passive: false })
    window.addEventListener('pointerup', onPointerUp)
    window.addEventListener('pointercancel', onPointerLeave)
    renderer.domElement.addEventListener('pointerleave', onPointerLeave)

    const onResize = () => {
      const w = Math.max(300, container.clientWidth)
      const h = Math.max(300, container.clientHeight)
      camera.aspect = w / h
      camera.updateProjectionMatrix()
      renderer.setSize(w, h)
      cssRenderer.setSize(w, h)
    }
    const resizeObs = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(onResize) : null
    resizeObs?.observe(container)

    let rafId = 0
    const timer = new THREE.Timer()
    const lookTarget = new THREE.Vector3()
    // 0 = house lights fully up, 1 = fully dimmed for the show
    let dimLevel = stateRef.current.houseLightsDim ? 1 : 0
    let lastOverlayOpacity = -1
    const projectorCool = new THREE.Color(0xbcd0ff)
    const projectorWarm = new THREE.Color(0xffd9b4)
    const screenLightColor = new THREE.Color()
    const lensDim = new THREE.Color(0x3a2410)
    const lensBright = new THREE.Color(0xffe2b8)
    const dlOff = new THREE.Color(0x0b0908)
    const dlOn = new THREE.Color(0xfff1dc)
    const coveOff = new THREE.Color(0x100803)
    const coveOn = new THREE.Color(0xffb46b)

    const renderLoop = () => {
      // Render the first frame synchronously so there is no blank black flash on mount
    camera.lookAt(
      overviewEye.x + Math.sin(overviewAim.yaw) * Math.cos(overviewAim.pitch) * 14,
      overviewEye.y + Math.sin(overviewAim.pitch) * 14,
      overviewEye.z - Math.cos(overviewAim.yaw) * Math.cos(overviewAim.pitch) * 14,
    )
    camera.updateMatrixWorld()
    renderer.render(scene, camera)
    cssRenderer.render(cssScene, camera)

    rafId = window.requestAnimationFrame(renderLoop)
      timer.update()
      const dt = Math.min(timer.getDelta(), 0.05)
      const elapsed = timer.getElapsed()
      const { selectedIds: sel, bestViewIds: best, trailerPlaying: playing, houseLightsDim: dim } =
        stateRef.current

      // Smooth continuous WASD / Arrow key movement
      const keys = rigRef.current.keys
      const speed = 6.2 * dt
      if (keys.has('w') || keys.has('arrowup')) moveCameraBy(speed, 0)
      if (keys.has('s') || keys.has('arrowdown')) moveCameraBy(-speed, 0)
      if (keys.has('a') || keys.has('arrowleft')) moveCameraBy(0, -speed)
      if (keys.has('d') || keys.has('arrowright')) moveCameraBy(0, speed)

      // House lights fade slowly, like a real auditorium dimmer (~3s)
      dimLevel += ((dim ? 1 : 0) - dimLevel) * (1 - Math.exp(-dt * 1.4))
      const lv = dimLevel
      const bright = 1 - lv

      // Projected picture flicker: gentle, film-like luminance changes
      const flicker =
        0.86 + Math.sin(elapsed * 1.7) * 0.07 + Math.sin(elapsed * 4.3 + 1.2) * 0.045 + Math.sin(elapsed * 11.1) * 0.025
      if (youtubeId) {
        screenLightColor.copy(projectorCool).lerp(projectorWarm, 0.5 + 0.5 * Math.sin(elapsed * 0.23))
      } else {
        screenLightColor.copy(screenTint)
      }

      // Screen canvas texture: matte black backing when YouTube trailer is active so no poster bleeds behind it
      if (screenCtx) {
        if (youtubeId) {
          screenCtx.fillStyle = '#050608'
          screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)
        } else {
          screenCtx.fillStyle = '#070911'
          screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)

          if (loadedBgImg) {
            const zoom = playing ? 1.06 + Math.sin(elapsed * 0.45) * 0.05 : 1.02
            const sw = screenCanvas.width * zoom
            const sh = screenCanvas.height * zoom
            const sx = (screenCanvas.width - sw) / 2
            const sy = (screenCanvas.height - sh) / 2
            screenCtx.globalAlpha = playing ? 0.94 : 0.85
            screenCtx.drawImage(loadedBgImg, sx, sy, sw, sh)
            screenCtx.globalAlpha = 1
          }

          const grad = screenCtx.createLinearGradient(0, 0, 0, screenCanvas.height)
          grad.addColorStop(0, 'rgba(6,8,16,0.2)')
          grad.addColorStop(1, 'rgba(6,8,16,0.82)')
          screenCtx.fillStyle = grad
          screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)

          screenCtx.textAlign = 'center'
          screenCtx.fillStyle = '#ff4d6d'
          screenCtx.font = 'bold 22px Inter, system-ui, sans-serif'
          screenCtx.fillText(
            playing ? 'NOW PLAYING TRAILER PREVIEW' : `${initFormatCode} · CINEMA SCREEN`,
            screenCanvas.width / 2,
            screenCanvas.height * 0.44,
          )
          screenCtx.fillStyle = '#ffffff'
          screenCtx.font = '900 58px Inter, system-ui, sans-serif'
          screenCtx.fillText(initMovieTitle.toUpperCase(), screenCanvas.width / 2, screenCanvas.height * 0.57)

          if (playing) {
            const pulseAlpha = 0.6 + Math.sin(elapsed * 4) * 0.25
            screenCtx.fillStyle = `rgba(255,255,255,${pulseAlpha})`
            screenCtx.font = '600 20px Inter, system-ui, sans-serif'
            screenCtx.fillText(
              'Watching trailer from your selected seat',
              screenCanvas.width / 2,
              screenCanvas.height * 0.68,
            )
          }

          // House lights wash out the picture
          if (bright > 0.01) {
            screenCtx.fillStyle = `rgba(214,204,192,${0.3 * bright})`
            screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)
          }
        }
        screenTexture.needsUpdate = true
      }

      if (washOverlayEl) {
        const op = Math.round(0.3 * bright * 100) / 100
        if (op !== lastOverlayOpacity) {
          washOverlayEl.style.opacity = String(op)
          lastOverlayOpacity = op
        }
      }

      // ---- Lighting mix: house lights up (pre-show) vs dimmed (show running) ----
      hemi.intensity = lerp(0.8, 0.012, lv)
      houseKey.intensity = lerp(1.0, 0.0, lv)
      for (const s of houseSpots) s.intensity = lerp(180, 0, lv)
      for (const wl of wallLights) wl.intensity = lerp(14, 0.5, lv)
      for (const m of washMats) m.opacity = lerp(0.95, 0.16, lv)
      sconceLensMat.color.copy(lensBright).lerp(lensDim, lv)
      downlightMat.color.copy(dlOn).lerp(dlOff, lv)
      coveMat.color.copy(coveOn).lerp(coveOff, lv)
      renderer.toneMappingExposure = lerp(1.05, 0.88, lv)

      screenFillLight.color.copy(screenLightColor)
      screenFillLight.intensity = lerp(0.2, 0.45, lv) * flicker
      screenBounceLight.color.copy(screenLightColor)
      screenBounceLight.intensity = lerp(8, 14, lv) * flicker
      screenHaloMat.color.copy(screenLightColor)
      screenHaloMat.opacity = lerp(0.05, 0.24, lv) * flicker

      const showBeam = playing ? lv : 0
      beam.material.uniforms.uOpacity.value = 0.2 * showBeam * flicker
      beam.material.uniforms.uTime.value = elapsed
      beam.material.uniforms.uColor.value.copy(screenLightColor)
      portMat.color.copy(screenLightColor).multiplyScalar(0.6 + 0.6 * showBeam)
      dustMat.opacity = 0.55 * showBeam
      if (showBeam > 0.02) {
        for (let i = 0; i < dustCount; i++) {
          const ph = dustPhase[i]
          dustPos[i * 3] = dustBase[i * 3] + Math.sin(elapsed * 0.21 + ph) * 0.12
          dustPos[i * 3 + 1] = dustBase[i * 3 + 1] + Math.sin(elapsed * 0.17 + ph * 1.7) * 0.18
          dustPos[i * 3 + 2] = dustBase[i * 3 + 2] + Math.cos(elapsed * 0.13 + ph) * 0.1
        }
        dustGeo.attributes.position.needsUpdate = true
      }

      fog.color.copy(fogBright).lerp(fogDim, lv)
      fog.density = lerp(0.008, 0.022, lv)
      ;(scene.background as THREE.Color).copy(fog.color)
      ledSpillMat.opacity = lerp(0.18, 0.4, lv)

      // Raycast hover (ignore the seat the camera is currently sitting in so it never blocks clicking other seats)
      const hitRecord = pickSeatAtPointer()
      if (hitRecord !== currentHovered) {
        currentHovered = hitRecord
        setHoveredSeat(hitRecord?.seat ?? null)
        callbacksRef.current.onHoverSeat?.(hitRecord?.seat ?? null)
      }
      if (hitRecord && hitRecord.seat.effectiveStatus === 'AVAILABLE') {
        renderer.domElement.style.cursor = 'pointer'
      } else {
        renderer.domElement.style.cursor = isDragging ? 'grabbing' : 'grab'
      }

      // Seat materials + mechanics (seat flips down, recliner reclines & raises its leg rest)
      const k = 1 - Math.exp(-dt * 6)
      const haloPulse = 0.5 + Math.sin(elapsed * 3.2) * 0.2
      haloMat.opacity = haloPulse
      for (const rec of seatRecords) {
        const isSel = sel.has(rec.seat.seatId)
        const liveStatus = stateRef.current.seatStatusById.get(rec.seat.seatId) ?? rec.seat.effectiveStatus
        const isAvail = liveStatus === 'AVAILABLE'
        const isBest = best.has(rec.seat.seatId)
        const isHov = currentHovered?.seat.seatId === rec.seat.seatId

        const visual: SeatVisualState = isSel
          ? 'selected'
          : !isAvail
            ? 'booked'
            : isHov
              ? 'hover'
              : isBest
                ? 'best'
                : 'available'
        if (rec.visual !== visual) {
          const m = seatMats[rec.kind][visual]
          for (const mesh of rec.stateMeshes) mesh.material = m
          rec.frameMesh.material =
            visual === 'hover'
              ? hoverFrameMat
              : rec.kind === 'recliner'
                ? reclinerFrameMat
                : frameMat
          rec.visual = visual
        }

        if (rec.cushionPivot) {
          // Empty cinema seats spring up; occupied / yours fold down
          const target = isSel || !isAvail ? 0 : isHov ? 0.55 : 1.15
          rec.cushionPivot.rotation.x += (target - rec.cushionPivot.rotation.x) * k
        }
        if (rec.backPivot && rec.footPivot) {
          const recline = isSel ? 1 : isHov ? 0.35 : 0
          rec.backPivot.rotation.x += (lerp(0.14, 0.5, recline) - rec.backPivot.rotation.x) * k
          rec.footPivot.rotation.x += (lerp(0, 1.38, recline) - rec.footPivot.rotation.x) * k
        }

        const isSeated = rigRef.current.lastFlownSeatId !== null
        const nearCam = currentCamPos.distanceToSquared(rec.pos) < 5.0
        rec.halo.visible = isSel
        rec.pin.visible = isSel && !isSeated && !nearCam
        if (rec.pin.visible) {
          rec.pin.position.y = rec.pinBaseY + Math.sin(elapsed * 2.4 + rec.seat.seatId) * 0.06
          rec.pin.rotation.y = elapsed * 1.5
        }
      }

      // Exponentially damped camera position & orientation
      const rig = rigRef.current
      const posFactor = 1 - Math.exp(-dt * 5.5)
      const rotFactor = 1 - Math.exp(-dt * 9.5)

      currentCamPos.lerp(rig.targetPos, posFactor)
      rig.currentYaw += (rig.targetYaw - rig.currentYaw) * rotFactor
      rig.currentPitch += (rig.targetPitch - rig.currentPitch) * rotFactor

      const cosPitch = Math.cos(rig.currentPitch)
      lookTarget.set(
        currentCamPos.x + Math.sin(rig.currentYaw) * cosPitch * 14,
        currentCamPos.y + Math.sin(rig.currentPitch) * 14,
        currentCamPos.z - Math.cos(rig.currentYaw) * cosPitch * 14,
      )
      camera.position.copy(currentCamPos)
      camera.lookAt(lookTarget)
      camera.updateMatrixWorld()

      if (cssWrapperEl) {
        cssWrapperEl.style.visibility =
          Math.abs(rig.currentYaw) > Math.PI * 0.48 ? 'hidden' : 'visible'
      }

      renderer.render(scene, camera)
      cssRenderer.render(cssScene, camera)
    }

    // Render the first frame synchronously so there is no blank black flash on mount
    camera.lookAt(
      overviewEye.x + Math.sin(overviewAim.yaw) * Math.cos(overviewAim.pitch) * 14,
      overviewEye.y + Math.sin(overviewAim.pitch) * 14,
      overviewEye.z - Math.cos(overviewAim.yaw) * Math.cos(overviewAim.pitch) * 14,
    )
    camera.updateMatrixWorld()
    renderer.render(scene, camera)
    cssRenderer.render(cssScene, camera)

    rafId = window.requestAnimationFrame(renderLoop)

    return () => {
      window.cancelAnimationFrame(rafId)
      timer.dispose()
      resizeObs?.disconnect()
      renderer.domElement.removeEventListener('pointerdown', onPointerDown)
      renderer.domElement.removeEventListener('pointermove', onPointerMove)
      renderer.domElement.removeEventListener('wheel', onWheel)
      window.removeEventListener('pointerup', onPointerUp)
      window.removeEventListener('pointercancel', onPointerLeave)
      renderer.domElement.removeEventListener('pointerleave', onPointerLeave)
      if (cssContainer) cssContainer.innerHTML = ''
      iframeRef.current = null
      const sharedGeos = new Set<THREE.BufferGeometry>([
        geoStandard.upholstery,
        geoStandard.cushion,
        geoStandard.frame,
        geoStandard.armPads,
        geoStandard.metal,
        geoPremium.upholstery,
        geoPremium.cushion,
        geoPremium.frame,
        geoPremium.armPads,
        geoPremium.metal,
        geoRecliner.upholstery,
        geoRecliner.back,
        geoRecliner.footrest,
        geoRecliner.frame,
        geoRecliner.metal,
      ])
      scene.traverse((obj) => {
        const o = obj as Partial<THREE.Mesh>
        if (o.geometry && !sharedGeos.has(o.geometry)) o.geometry.dispose()
        const mat = o.material
        if (Array.isArray(mat)) mat.forEach((mm) => mm.dispose())
        else mat?.dispose()
      })
      for (const set of Object.values(seatMats)) {
        for (const m of Object.values(set)) m.dispose()
      }
      floorCarpet.dispose()
      riserCarpet.dispose()
      screenTexture.dispose()
      renderer.dispose()
    }
  }, [layoutKey, youtubeId])

  const activeMetrics = useMemo(() => {
    if (!activeSeat) return null
    return computeSeatRemark(activeSeat, rowsOrder, maxColumn)
  }, [activeSeat, rowsOrder, maxColumn])

  const seatKindsPresent = useMemo(() => {
    const kinds = new Set<SeatKind>()
    for (const s of seats) kinds.add(classifySeatKind(s.categoryName))
    return kinds
  }, [seats])

  const hoveredKind = hoveredSeat ? classifySeatKind(hoveredSeat.categoryName) : null

  return (
    <section
      ref={sectionRef}
      aria-label="3D Cinema Seat Preview"
      className={cn(
        'relative flex flex-col overflow-hidden border border-white/15 bg-[#050506] text-white shadow-2xl',
        isFullscreen ? 'h-screen w-screen rounded-none' : 'rounded-2xl',
      )}
    >
      {/* 3D WebGL Canvas Mount + Projected Screen Wrapper */}
      <div className={cn('relative w-full', isFullscreen ? 'flex-1' : 'h-[420px] sm:h-[500px] lg:h-[560px]')}>
        <div ref={mountRef} className="h-full w-full">
          {!webglSupported && (
            <div className="flex h-full w-full flex-col items-center justify-center gap-2 bg-gradient-to-b from-[#0b0e18] to-[#04050a] p-6 text-center">
              <AppIcon name="film" size={28} className="text-crimson" />
              <p className="text-sm font-bold text-white">3D Cinema Screen — {movieTitle}</p>
              <p className="max-w-md text-xs text-white/70">
                Select seats on the interactive auditorium map below to preview your viewing angle and confirm your seats.
              </p>
            </div>
          )}
        </div>

        {/* CSS3D mount for the non-interactive movie trailer fixed to the 3D screen */}
        <div
          ref={cssMountRef}
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 z-10 overflow-hidden select-none"
        />

        {/* Top HUD */}
        <div className="pointer-events-none absolute inset-x-0 top-0 z-20 flex flex-wrap items-start justify-between gap-2 bg-gradient-to-b from-black/75 via-black/30 to-transparent p-4">
          <div className="space-y-0.5">
            <div className="flex items-center gap-2">
              <span className="inline-flex items-center gap-1 rounded-full bg-crimson/90 px-2.5 py-0.5 text-[10px] font-bold uppercase tracking-wider text-white">
                3D Cinema Preview
              </span>
              <span className="text-xs font-medium text-white/80">
                {theaterName} · {screenName}
              </span>
            </div>
            <p className="text-sm font-bold text-white">
              {isSeatedView && activeSeat
                ? `Seated View: ${activeSeat.label} (${activeSeat.categoryName})`
                : 'Auditorium Explore — Scroll / WASD to move, drag to look, click any seat'}
            </p>
          </div>

          <div className="pointer-events-auto flex items-center gap-2">
            {activeMetrics && (
              <div className="flex items-center gap-2 rounded-xl border border-white/15 bg-black/65 px-3 py-1.5 text-[11px] backdrop-blur-md">
                <span
                  className={cn(
                    'font-semibold',
                    activeMetrics.verdictTone === 'ideal'
                      ? 'text-emerald-400'
                      : activeMetrics.verdictTone === 'caution'
                        ? 'text-amber-300'
                        : 'text-rose-400',
                  )}
                >
                  {activeMetrics.verdict}
                </span>
                <span className="text-white/50">·</span>
                <span className="text-white/85">{activeMetrics.distanceMeters.toFixed(1)}m from screen</span>
              </div>
            )}

            <button
              type="button"
              onClick={() => void toggleFullscreen()}
              aria-label={isFullscreen ? 'Exit fullscreen' : 'Enter fullscreen'}
              title={isFullscreen ? 'Exit Fullscreen' : 'Fullscreen Theatre View'}
              className="inline-flex items-center gap-1.5 rounded-xl border border-white/20 bg-black/65 px-3 py-1.5 text-xs font-semibold text-white backdrop-blur-md transition-colors hover:bg-crimson"
            >
              <span>{isFullscreen ? '✕ Exit Fullscreen' : '⛶ Fullscreen'}</span>
            </button>
          </div>
        </div>

        {/* Hover Tooltip Pill */}
        {hoveredSeat && (
          <div className="pointer-events-none absolute top-16 left-1/2 z-20 -translate-x-1/2 rounded-full border border-white/20 bg-black/85 px-3.5 py-1 text-xs font-semibold text-white shadow-lg backdrop-blur-md">
            {hoveredSeat.label} · {hoveredSeat.categoryName}
            {hoveredKind === 'recliner' ? ' (Leather Recliner)' : ''} · {formatInr(hoveredSeat.price)} ·{' '}
            <span
              className={
                hoveredSeat.effectiveStatus === 'AVAILABLE' ? 'text-emerald-400' : 'text-white/50'
              }
            >
              {hoveredSeat.effectiveStatus === 'AVAILABLE' ? 'Available' : 'Taken'}
            </span>
          </div>
        )}

        {/* Seat type legend */}
        <div className="pointer-events-none absolute bottom-4 left-4 z-20 flex flex-wrap items-center gap-2 rounded-xl border border-white/10 bg-black/55 px-3 py-1.5 text-[10px] text-white/80 backdrop-blur-md">
          {seatKindsPresent.has('recliner') && (
            <span className="inline-flex items-center gap-1">
              <span className="h-2.5 w-3.5 rounded-sm bg-[#7c2a24]" /> Leather Recliner
            </span>
          )}
          {seatKindsPresent.has('premium') && (
            <span className="inline-flex items-center gap-1">
              <span className="h-2.5 w-2.5 rounded-sm bg-[#5d1022]" /> Premium
            </span>
          )}
          {seatKindsPresent.has('standard') && (
            <span className="inline-flex items-center gap-1">
              <span className="h-2.5 w-2.5 rounded-sm bg-[#7a1424]" /> Classic
            </span>
          )}
          <span className="inline-flex items-center gap-1">
            <span className="h-2.5 w-2.5 rounded-sm bg-[#ff3a64]" /> Yours
          </span>
          <span className="inline-flex items-center gap-1">
            <span className="h-2.5 w-2.5 rounded-sm bg-[#2c2d33]" /> Booked
          </span>
        </div>

        {/* Floating Explore Pad (Forward / Back / Left / Right) */}
        <div className="pointer-events-auto absolute right-4 bottom-4 z-20 flex flex-col items-center gap-1 rounded-2xl border border-white/15 bg-black/65 p-1.5 backdrop-blur-md">
          <button
            type="button"
            aria-label="Move forward toward screen"
            onClick={() => moveCameraBy(2.0, 0)}
            className="flex h-7 w-7 items-center justify-center rounded-lg bg-white/10 text-xs font-bold text-white hover:bg-crimson"
            title="Move Forward (W / ↑)"
          >
            ▲
          </button>
          <div className="flex items-center gap-1">
            <button
              type="button"
              aria-label="Move left"
              onClick={() => moveCameraBy(0, -1.8)}
              className="flex h-7 w-7 items-center justify-center rounded-lg bg-white/10 text-xs font-bold text-white hover:bg-crimson"
              title="Move Left (A / ←)"
            >
              ◀
            </button>
            <button
              type="button"
              aria-label="Move backward"
              onClick={() => moveCameraBy(-2.0, 0)}
              className="flex h-7 w-7 items-center justify-center rounded-lg bg-white/10 text-xs font-bold text-white hover:bg-crimson"
              title="Move Backward (S / ↓)"
            >
              ▼
            </button>
            <button
              type="button"
              aria-label="Move right"
              onClick={() => moveCameraBy(0, 1.8)}
              className="flex h-7 w-7 items-center justify-center rounded-lg bg-white/10 text-xs font-bold text-white hover:bg-crimson"
              title="Move Right (D / →)"
            >
              ▶
            </button>
          </div>
        </div>
      </div>

      {/* Bottom Dock */}
      <div className="relative z-20 flex flex-wrap items-center justify-between gap-3 border-t border-white/10 bg-[#0c0f1a]/95 px-4 py-2.5 backdrop-blur-md">
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={resetToOverview}
            className="inline-flex items-center gap-1.5 rounded-full border border-white/15 bg-white/5 px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-white/15"
          >
            <span>↑ {isSeatedView ? 'Stand Up (Overview)' : 'Reset Overview'}</span>
          </button>
        </div>

        <div className="flex items-center gap-2">
          {youtubeId && (
            <button
              type="button"
              onClick={toggleSound}
              aria-pressed={soundOn}
              aria-label={soundOn ? 'Mute trailer volume' : 'Unmute trailer volume'}
              className={cn(
                'rounded-full border px-3 py-1 text-[11px] font-semibold transition-colors',
                soundOn
                  ? 'border-crimson bg-crimson text-white'
                  : 'border-white/15 bg-white/5 text-white/85 hover:bg-white/15',
              )}
            >
              {soundOn ? '🔊 Sound: On' : '🔇 Sound: Off'}
            </button>
          )}
          <button
            type="button"
            onClick={() => setHouseLightsDim((d) => !d)}
            aria-pressed={!houseLightsDim}
            title={houseLightsDim ? 'Bring the house lights up' : 'Dim the house lights for the show'}
            className={cn(
              'rounded-full border px-3 py-1 text-[11px] font-medium transition-colors',
              houseLightsDim
                ? 'border-white/15 bg-white/5 text-white/80 hover:bg-white/15'
                : 'border-amber-300/60 bg-amber-300/15 text-amber-100 hover:bg-amber-300/25',
            )}
          >
            {houseLightsDim ? '🌙 Lights: Dim (Showtime)' : '💡 Lights: Bright (House Lights)'}
          </button>
          <span className="hidden text-[11px] text-white/60 sm:inline">
            Scroll / WASD to walk · Drag to look · Click seat
          </span>
        </div>
      </div>
    </section>
  )
}
