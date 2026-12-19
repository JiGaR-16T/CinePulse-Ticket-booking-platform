import { useEffect, useMemo, useRef, useState } from 'react'
import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js'
import { CSS3DObject, CSS3DRenderer } from 'three/examples/jsm/renderers/CSS3DRenderer.js'
import { AppIcon } from '../../components/ui/AppIcon'
import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'
import type { SeatLayoutItemDto } from '../../types'

const YOUTUBE_ID_PATTERN = /^[A-Za-z0-9_-]{11}$/

export function extractYouTubeVideoId(raw: string | null | undefined): string | null {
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
  group: THREE.Group
  cushionPivot: THREE.Group
  cushionMat: THREE.MeshStandardMaterial
  backMat: THREE.MeshStandardMaterial
  pos: THREE.Vector3
  angle: number
}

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

  const layoutKey = useMemo(
    () => `${rowsOrder.join('|')}:${seats.length}:${maxColumn}`,
    [rowsOrder, seats.length, maxColumn],
  )

  const latestLayoutRef = useRef({ seats, rowsOrder, maxColumn, posterUrl, backdropUrl, movieTitle, formatCode })
  useEffect(() => {
    latestLayoutRef.current = { seats, rowsOrder, maxColumn, posterUrl, backdropUrl, movieTitle, formatCode }
  }, [seats, rowsOrder, maxColumn, posterUrl, backdropUrl, movieTitle, formatCode])

  const rowCount = Math.max(1, rowsOrder.length)
  const rowGap = 1.24
  const stepRise = 0.34
  const firstRowZ = -4.2
  const lastRowZ = firstRowZ + (rowCount - 1) * rowGap
  const lastRowY = (rowCount - 1) * stepRise
  const screenAimPoint = useMemo(() => new THREE.Vector3(0, 4.15, -11.2), [])
  const overviewAimPoint = useMemo(() => new THREE.Vector3(0, 2.75, -10.2), [])

  const overviewEye = useMemo(
    () => new THREE.Vector3(0, lastRowY + 2.65, lastRowZ + 2.6),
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

  const seatPosMapRef = useRef<Map<number, { pos: THREE.Vector3; angle: number }>>(new Map())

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
    // Position camera slightly forward of the backrest at eye height so you sit IN the seat looking at the screen & rows ahead
    const seatEye = new THREE.Vector3(entry.pos.x, entry.pos.y + 1.24, entry.pos.z - 0.24)
    const aim = computeAimAngles(seatEye, screenAimPoint)
    rigRef.current.targetPos.copy(seatEye)
    rigRef.current.targetYaw = aim.yaw
    rigRef.current.targetPitch = aim.pitch
    return true
  }

  // Smoothly fly camera to the selected seat ONLY when the selected seatId actually changes
  useEffect(() => {
    if (!activeSeat) {
      if (rigRef.current.lastFlownSeatId !== null) {
        resetToOverview()
      }
      return
    }
    if (rigRef.current.lastFlownSeatId === activeSeat.seatId) return
    flyToSeat(activeSeat)
  }, [activeSeat, screenAimPoint])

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
      setWebglSupported(false)
      return
    }

    const width = Math.max(300, container.clientWidth)
    const height = Math.max(300, container.clientHeight)
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
    renderer.setSize(width, height)
    renderer.toneMapping = THREE.ACESFilmicToneMapping
    renderer.toneMappingExposure = 1.25
    container.innerHTML = ''
    container.appendChild(renderer.domElement)

    const scene = new THREE.Scene()
    scene.background = new THREE.Color(0x090b12)
    scene.fog = new THREE.FogExp2(0x090b12, 0.012)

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

    const {
      posterUrl: initPosterUrl,
      backdropUrl: initBackdropUrl,
      movieTitle: initMovieTitle,
      formatCode: initFormatCode,
    } = latestLayoutRef.current

    const camera = new THREE.PerspectiveCamera(58, width / height, 0.1, 120)
    camera.position.copy(overviewEye)
    rigRef.current.targetPos.copy(overviewEye)
    rigRef.current.targetYaw = overviewAim.yaw
    rigRef.current.targetPitch = overviewAim.pitch
    rigRef.current.currentYaw = overviewAim.yaw
    rigRef.current.currentPitch = overviewAim.pitch

    const currentCamPos = camera.position.clone()

    // Warm, balanced cinema lighting
    const ambientLight = new THREE.AmbientLight(0xd6deff, 0.9)
    scene.add(ambientLight)

    const warmHouseLight = new THREE.DirectionalLight(0xffdfb8, 1.45)
    warmHouseLight.position.set(0, 14, 8)
    scene.add(warmHouseLight)

    const rearFillLight = new THREE.DirectionalLight(0x88a4e6, 0.6)
    rearFillLight.position.set(0, 6, -12)
    scene.add(rearFillLight)

    const screenBounceLight = new THREE.PointLight(0xffe0c2, 5.5, 42, 1.25)
    screenBounceLight.position.set(0, 4.0, -8.2)
    scene.add(screenBounceLight)

    // Auditorium dimensions hugging the seating block cleanly
    const roomWidth = Math.max(18, maxColumn * 1.12 + 6.5)
    const roomBackZ = lastRowZ + 5.2
    const roomFrontZ = -12.4
    const roomLength = roomBackZ - roomFrontZ
    const roomCenterZ = (roomBackZ + roomFrontZ) / 2

    rigRef.current.roomHalfW = roomWidth / 2
    rigRef.current.minZ = -8.0
    rigRef.current.maxZ = roomBackZ - 1.2

    const floorMat = new THREE.MeshStandardMaterial({
      color: 0x131724,
      roughness: 0.85,
      metalness: 0.08,
    })
    const wallMat = new THREE.MeshStandardMaterial({
      color: 0x171b29,
      roughness: 0.8,
      metalness: 0.12,
    })
    const acousticPanelMat = new THREE.MeshStandardMaterial({
      color: 0x1e2436,
      roughness: 0.72,
      metalness: 0.15,
    })

    const baseFloor = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomLength), floorMat)
    baseFloor.rotation.x = -Math.PI / 2
    baseFloor.position.set(0, -0.05, roomCenterZ)
    scene.add(baseFloor)

    const leftWall = new THREE.Mesh(new THREE.PlaneGeometry(roomLength, 12.5), wallMat)
    leftWall.rotation.y = Math.PI / 2
    leftWall.position.set(-roomWidth / 2, 5.8, roomCenterZ)
    scene.add(leftWall)

    const rightWall = new THREE.Mesh(new THREE.PlaneGeometry(roomLength, 12.5), wallMat)
    rightWall.rotation.y = -Math.PI / 2
    rightWall.position.set(roomWidth / 2, 5.8, roomCenterZ)
    scene.add(rightWall)

    const backWall = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, 12.5), wallMat)
    backWall.rotation.y = Math.PI
    backWall.position.set(0, 5.8, roomBackZ)
    scene.add(backWall)

    const ceiling = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomLength), wallMat)
    ceiling.rotation.x = Math.PI / 2
    ceiling.position.set(0, 11.8, roomCenterZ)
    scene.add(ceiling)

    // Acoustic wall panels & warm amber sconces
    const panelGeo = new THREE.BoxGeometry(0.18, 7.2, 2.0)
    const sconceMat = new THREE.MeshBasicMaterial({ color: 0xffb703 })
    const sconceGeo = new THREE.BoxGeometry(0.12, 1.3, 0.14)

    for (let z = -8.5; z <= roomBackZ - 2; z += 3.4) {
      const lp = new THREE.Mesh(panelGeo, acousticPanelMat)
      lp.position.set(-roomWidth / 2 + 0.1, 4.4, z)
      scene.add(lp)

      const rp = new THREE.Mesh(panelGeo, acousticPanelMat)
      rp.position.set(roomWidth / 2 - 0.1, 4.4, z)
      scene.add(rp)

      const ls = new THREE.Mesh(sconceGeo, sconceMat)
      ls.position.set(-roomWidth / 2 + 0.22, 4.6, z)
      scene.add(ls)

      const rs = new THREE.Mesh(sconceGeo, sconceMat)
      rs.position.set(roomWidth / 2 - 0.22, 4.6, z)
      scene.add(rs)
    }

    // Stage under screen
    const stageMesh = new THREE.Mesh(
      new THREE.BoxGeometry(16.8, 0.55, 2.4),
      new THREE.MeshStandardMaterial({ color: 0x0e111b, roughness: 0.75 }),
    )
    stageMesh.position.set(0, 0.22, -10.5)
    scene.add(stageMesh)

    // Curved/framed Cinema Screen (16:9 widescreen when trailer plays so there is zero poster bleed or pillarboxing)
    const screenW = 14.8
    const screenH = 8.32
    const screenY = 4.75
    const screenZ = -11.2

    const screenCanvas = document.createElement('canvas')
    screenCanvas.width = 1280
    screenCanvas.height = 720
    const screenCtx = screenCanvas.getContext('2d')
    const screenTexture = new THREE.CanvasTexture(screenCanvas)
    screenTexture.colorSpace = THREE.SRGBColorSpace

    let loadedBgImg: HTMLImageElement | null = null
    const imgSrc = initBackdropUrl || initPosterUrl
    if (imgSrc) {
      const img = new Image()
      img.crossOrigin = 'anonymous'
      img.onload = () => {
        loadedBgImg = img
      }
      img.src = imgSrc
    }

    const screenGeo = new THREE.PlaneGeometry(screenW, screenH, 36, 1)
    const posAttr = screenGeo.attributes.position
    for (let i = 0; i < posAttr.count; i++) {
      const vx = posAttr.getX(i)
      const curveZ = vx * vx * 0.011
      posAttr.setZ(i, curveZ)
    }
    screenGeo.computeVertexNormals()

    const screenMat = new THREE.MeshBasicMaterial({ map: screenTexture })
    const screenMesh = new THREE.Mesh(screenGeo, screenMat)
    screenMesh.position.set(0, screenY, screenZ)
    scene.add(screenMesh)

    // Mount the YouTube iframe as a true CSS3DObject locked to the 3D screen's exact world position & size
    let cssScreenObj: CSS3DObject | null = null
    let cssWrapperEl: HTMLDivElement | null = null
    if (youtubeId && cssContainer) {
      const wrapper = document.createElement('div')
      wrapper.style.width = '1280px'
      wrapper.style.height = '720px'
      wrapper.style.background = '#000'
      wrapper.style.pointerEvents = 'none'
      wrapper.style.overflow = 'hidden'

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
      iframeRef.current = iframe
      cssWrapperEl = wrapper

      cssScreenObj = new CSS3DObject(wrapper)
      // Place slightly in front of the screen curve so the curved mesh never pokes through the edges
      cssScreenObj.position.set(0, screenY, screenZ + 0.65)
      const scale = screenW / 1280
      cssScreenObj.scale.set(scale, scale, scale)
      cssScene.add(cssScreenObj)
    }

    const topMask = new THREE.Mesh(
      new THREE.BoxGeometry(15.6, 0.28, 0.35),
      new THREE.MeshStandardMaterial({ color: 0x050608 }),
    )
    topMask.position.set(0, screenY + screenH / 2 + 0.14, screenZ + 0.4)
    scene.add(topMask)

    // Build curved tiered seating & plush rounded 3D seats
    const seatRecords: SeatMeshRecord[] = []
    const pickableMeshes: THREE.Object3D[] = []
    const meshToRecord = new Map<THREE.Object3D, SeatMeshRecord>()
    const posMap = new Map<number, { pos: THREE.Vector3; angle: number }>()

    const seatW = 0.58
    const seatGap = 0.9
    const arcRadiusBase = 24
    const centerCol = (Math.max(1, maxColumn) + 1) / 2

    const cushionGeo = new RoundedBoxGeometry(seatW, 0.14, 0.5, 3, 0.045)
    cushionGeo.translate(0, 0, -0.22)
    const backGeo = new RoundedBoxGeometry(seatW, 0.66, 0.14, 3, 0.05)
    const armGeo = new RoundedBoxGeometry(0.08, 0.28, 0.48, 2, 0.025)
    const armMat = new THREE.MeshStandardMaterial({ color: 0x1e2436, roughness: 0.55 })
    const tierStepMat = new THREE.MeshStandardMaterial({ color: 0x161b2a, roughness: 0.85 })
    const aisleLightMat = new THREE.MeshBasicMaterial({ color: 0xffb703 })

    rowsOrder.forEach((_, rIdx) => {
      const y = rIdx * stepRise
      const z = firstRowZ + rIdx * rowGap
      const riser = new THREE.Mesh(
        new THREE.BoxGeometry(roomWidth - 1.2, Math.max(0.18, y + 0.18), rowGap),
        tierStepMat,
      )
      riser.position.set(0, (y - 0.18) / 2, z)
      scene.add(riser)

      const stepGlow = new THREE.Mesh(new THREE.BoxGeometry(0.24, 0.04, 0.08), aisleLightMat)
      stepGlow.position.set(-((maxColumn * seatGap) / 2 + 0.85), y + 0.03, z - 0.5)
      scene.add(stepGlow)
      const stepGlowR = new THREE.Mesh(new THREE.BoxGeometry(0.24, 0.04, 0.08), aisleLightMat)
      stepGlowR.position.set((maxColumn * seatGap) / 2 + 0.85, y + 0.03, z - 0.5)
      scene.add(stepGlowR)
    })

    for (const seat of seats) {
      const rIdx = Math.max(0, rowsOrder.indexOf(seat.row))
      const colOffset = (seat.column - centerCol) * seatGap
      const rowZ = firstRowZ + rIdx * rowGap
      const arcBend = (colOffset * colOffset) / (2 * (arcRadiusBase + rIdx))
      const x = colOffset
      const y = rIdx * stepRise
      const z = rowZ - arcBend
      const angle = Math.atan2(-x, 12 + z) * 0.45

      const seatGroup = new THREE.Group()
      seatGroup.position.set(x, y, z)
      seatGroup.rotation.y = angle

      const cushionMat = new THREE.MeshStandardMaterial({ color: 0x334166, roughness: 0.5 })
      const backMat = new THREE.MeshStandardMaterial({ color: 0x3d4e78, roughness: 0.45 })

      const cushionPivot = new THREE.Group()
      cushionPivot.position.set(0, 0.38, 0.16)
      const cushion = new THREE.Mesh(cushionGeo, cushionMat)
      cushionPivot.add(cushion)

      const backrest = new THREE.Mesh(backGeo, backMat)
      backrest.position.set(0, 0.72, 0.22)
      backrest.rotation.x = 0.14

      const leftArm = new THREE.Mesh(armGeo, armMat)
      leftArm.position.set(-seatW / 2 - 0.04, 0.5, 0.02)
      const rightArm = new THREE.Mesh(armGeo, armMat)
      rightArm.position.set(seatW / 2 + 0.04, 0.5, 0.02)

      seatGroup.add(cushionPivot, backrest, leftArm, rightArm)
      scene.add(seatGroup)

      const record: SeatMeshRecord = {
        seat,
        group: seatGroup,
        cushionPivot,
        cushionMat,
        backMat,
        pos: new THREE.Vector3(x, y, z),
        angle,
      }
      seatRecords.push(record)
      posMap.set(seat.seatId, { pos: record.pos, angle })

      for (const child of [cushion, backrest]) {
        pickableMeshes.push(child)
        meshToRecord.set(child, record)
      }
    }
    seatPosMapRef.current = posMap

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

    const onPointerDown = (e: PointerEvent) => {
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
        if (Math.abs(dx) > 3 || Math.abs(dy) > 3) {
          dragMoved = true
        }
        // Smooth, natural look-around sensitivity; stays stably wherever you look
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

    const onPointerUp = () => {
      if (!dragMoved && currentHovered && !callbacksRef.current.disabled) {
        const seat = currentHovered.seat
        if (seat.effectiveStatus === 'AVAILABLE') {
          callbacksRef.current.onSelectSeat(seat)
        }
      }
      isDragging = false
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
    renderer.domElement.addEventListener('pointerdown', onPointerDown)
    renderer.domElement.addEventListener('pointermove', onPointerMove)
    renderer.domElement.addEventListener('wheel', onWheel, { passive: false })
    window.addEventListener('pointerup', onPointerUp)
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
    const clock = new THREE.Clock()
    const lookTarget = new THREE.Vector3()

    const renderLoop = () => {
      rafId = window.requestAnimationFrame(renderLoop)
      const dt = Math.min(clock.getDelta(), 0.05)
      const elapsed = clock.elapsedTime
      const { selectedIds: sel, bestViewIds: best, trailerPlaying: playing, houseLightsDim: dim } =
        stateRef.current

      // Smooth continuous WASD / Arrow key movement
      const keys = rigRef.current.keys
      const speed = 6.2 * dt
      if (keys.has('w') || keys.has('arrowup')) moveCameraBy(speed, 0)
      if (keys.has('s') || keys.has('arrowdown')) moveCameraBy(-speed, 0)
      if (keys.has('a') || keys.has('arrowleft')) moveCameraBy(0, -speed)
      if (keys.has('d') || keys.has('arrowright')) moveCameraBy(0, speed)

      // Screen canvas texture: matte black backing when YouTube trailer is active so no poster bleeds behind it
      if (screenCtx) {
        if (youtubeId) {
          screenCtx.fillStyle = '#050608'
          screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)
          screenBounceLight.intensity = 5.0 + Math.sin(elapsed * 2.5) * 1.2
          screenBounceLight.color.setHSL((elapsed * 0.05) % 1, 0.55, 0.58)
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
            screenBounceLight.intensity = 6.5 + Math.sin(elapsed * 3.5) * 2.0
            screenBounceLight.color.setHSL((elapsed * 0.08) % 1, 0.72, 0.62)
            screenCtx.fillStyle = `rgba(255,255,255,${pulseAlpha})`
            screenCtx.font = '600 20px Inter, system-ui, sans-serif'
            screenCtx.fillText(
              'Watching trailer from your selected seat',
              screenCanvas.width / 2,
              screenCanvas.height * 0.68,
            )
          } else {
            screenBounceLight.intensity = dim ? 4.0 : 5.5
            screenBounceLight.color.setHex(0xffe0c2)
          }
        }
        screenTexture.needsUpdate = true
      }

      // House lights (Dim = dark cinema atmosphere lit by screen; Bright = full overhead house lights)
      const targetAmbient = dim ? 0.25 : 1.35
      const targetWarm = dim ? 0.15 : 2.2
      const targetRear = dim ? 0.2 : 0.9
      const lightFade = 1 - Math.exp(-dt * 5)
      ambientLight.intensity += (targetAmbient - ambientLight.intensity) * lightFade
      warmHouseLight.intensity += (targetWarm - warmHouseLight.intensity) * lightFade
      rearFillLight.intensity += (targetRear - rearFillLight.intensity) * lightFade
      sconceMat.color.setHex(dim ? 0x805600 : 0xffcc33)

      // Raycast hover
      raycaster.setFromCamera(pointer, camera)
      const hits = raycaster.intersectObjects(pickableMeshes, false)
      const hitRecord = hits.length > 0 ? meshToRecord.get(hits[0].object) ?? null : null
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

      // Seat materials & cushion fold animation
      for (const rec of seatRecords) {
        const isSel = sel.has(rec.seat.seatId)
        const liveStatus = stateRef.current.seatStatusById.get(rec.seat.seatId) ?? rec.seat.effectiveStatus
        const isAvail = liveStatus === 'AVAILABLE'
        const isBest = best.has(rec.seat.seatId)
        const isHov = currentHovered?.seat.seatId === rec.seat.seatId

        const targetFold = isSel || !isAvail ? 0 : 0.85
        rec.cushionPivot.rotation.x += (targetFold - rec.cushionPivot.rotation.x) * (1 - Math.exp(-dt * 9))

        if (isSel) {
          rec.cushionMat.color.setHex(0xf84464)
          rec.backMat.color.setHex(0xff5c7a)
          rec.cushionMat.emissive.setHex(0x660b1d)
          rec.backMat.emissive.setHex(0x660b1d)
        } else if (!isAvail) {
          rec.cushionMat.color.setHex(0x1b202e)
          rec.backMat.color.setHex(0x222838)
          rec.cushionMat.emissive.setHex(0x000000)
          rec.backMat.emissive.setHex(0x000000)
        } else if (isHov) {
          rec.cushionMat.color.setHex(0x10b981)
          rec.backMat.color.setHex(0x34d399)
          rec.cushionMat.emissive.setHex(0x064e3b)
          rec.backMat.emissive.setHex(0x064e3b)
        } else if (isBest) {
          rec.cushionMat.color.setHex(0x475c8c)
          rec.backMat.color.setHex(0x576fa6)
          rec.cushionMat.emissive.setHex(0x2e2104)
          rec.backMat.emissive.setHex(0x2e2104)
        } else {
          rec.cushionMat.color.setHex(0x313e61)
          rec.backMat.color.setHex(0x3d4d78)
          rec.cushionMat.emissive.setHex(0x000000)
          rec.backMat.emissive.setHex(0x000000)
        }
      }

      // Exponentially damped camera position & orientation (buttery smooth and 100% stable!)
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
        // Hide CSS3D screen when looking behind (> ~85 deg away from front wall)
        cssWrapperEl.style.visibility =
          Math.abs(rig.currentYaw) > Math.PI * 0.48 ? 'hidden' : 'visible'
      }

      renderer.render(scene, camera)
      cssRenderer.render(cssScene, camera)
    }

    rafId = window.requestAnimationFrame(renderLoop)

    return () => {
      window.cancelAnimationFrame(rafId)
      resizeObs?.disconnect()
      renderer.domElement.removeEventListener('pointerdown', onPointerDown)
      renderer.domElement.removeEventListener('pointermove', onPointerMove)
      renderer.domElement.removeEventListener('wheel', onWheel)
      window.removeEventListener('pointerup', onPointerUp)
      renderer.domElement.removeEventListener('pointerleave', onPointerLeave)
      if (cssContainer) cssContainer.innerHTML = ''
      iframeRef.current = null
      renderer.dispose()
    }
  }, [layoutKey, youtubeId])

  const activeMetrics = useMemo(() => {
    if (!activeSeat) return null
    return computeSeatRemark(activeSeat, rowsOrder, maxColumn)
  }, [activeSeat, rowsOrder, maxColumn])

  return (
    <section
      ref={sectionRef}
      aria-label="3D Cinema Seat Preview"
      className={cn(
        'relative flex flex-col overflow-hidden border border-white/15 bg-[#090b12] text-white shadow-2xl',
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
            {hoveredSeat.label} · {hoveredSeat.categoryName} · {formatInr(hoveredSeat.price)} ·{' '}
            <span
              className={
                hoveredSeat.effectiveStatus === 'AVAILABLE' ? 'text-emerald-400' : 'text-white/50'
              }
            >
              {hoveredSeat.effectiveStatus === 'AVAILABLE' ? 'Available' : 'Taken'}
            </span>
          </div>
        )}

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
            className="rounded-full border border-white/15 bg-white/5 px-3 py-1 text-[11px] font-medium text-white/80 hover:bg-white/15"
          >
            {houseLightsDim ? 'Lights: Dim' : 'Lights: Bright'}
          </button>
          <span className="hidden text-[11px] text-white/60 sm:inline">
            Scroll / WASD to walk · Drag to look · Click seat
          </span>
        </div>
      </div>
    </section>
  )
}
