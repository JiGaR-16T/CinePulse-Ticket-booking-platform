import { useEffect, useMemo, useRef, useState } from 'react'
import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js'
import { AppIcon } from '../../components/ui/AppIcon'
import { cn } from '../../lib/classNames'
import { formatInr } from '../../lib/money'
import type { SeatLayoutItemDto } from '../../types'
import { computeSeatGeometry } from './seatGeometry'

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
  const mountRef = useRef<HTMLDivElement | null>(null)
  const [webglSupported, setWebglSupported] = useState(true)
  const [hoveredSeat, setHoveredSeat] = useState<SeatLayoutItemDto | null>(null)
  const [isSeatedView, setIsSeatedView] = useState(false)
  const [trailerPlaying, setTrailerPlaying] = useState(false)
  const [houseLightsDim, setHouseLightsDim] = useState(false)

  const youtubeId = useMemo(
    () => extractYouTubeVideoId(trailerWatchUrl) ?? extractYouTubeVideoId(trailerUrl),
    [trailerWatchUrl, trailerUrl],
  )

  const callbacksRef = useRef({ onSelectSeat, onHoverSeat, disabled })
  useEffect(() => {
    callbacksRef.current = { onSelectSeat, onHoverSeat, disabled }
  }, [onSelectSeat, onHoverSeat, disabled])

  const stateRef = useRef({
    selectedIds,
    bestViewIds,
    trailerPlaying,
    houseLightsDim,
  })
  useEffect(() => {
    stateRef.current = { selectedIds, bestViewIds, trailerPlaying, houseLightsDim }
  }, [selectedIds, bestViewIds, trailerPlaying, houseLightsDim])

  // Camera rig state supporting both smooth Bezier seat flight and free-roam WASD / wheel / drag exploration
  const overviewEye = useMemo(
    () => new THREE.Vector3(0, Math.max(6.2, rowsOrder.length * 0.45 + 3.2), Math.max(11.5, rowsOrder.length * 1.15 + 4)),
    [rowsOrder.length],
  )

  const rigRef = useRef<{
    targetPos: THREE.Vector3
    targetLook: THREE.Vector3
    yawOffset: number
    pitchOffset: number
    keys: Set<string>
    roomHalfW: number
    minZ: number
    maxZ: number
  }>({
    targetPos: new THREE.Vector3(0, 6.5, 13),
    targetLook: new THREE.Vector3(0, 2.8, -11),
    yawOffset: 0,
    pitchOffset: 0,
    keys: new Set(),
    roomHalfW: 11,
    minZ: -8.5,
    maxZ: 18,
  })

  const seatPosMapRef = useRef<Map<number, { pos: THREE.Vector3; angle: number }>>(new Map())

  const resetToOverview = () => {
    setIsSeatedView(false)
    rigRef.current.targetPos.copy(overviewEye)
    rigRef.current.targetLook.set(0, 2.5, -10.5)
    rigRef.current.yawOffset = 0
    rigRef.current.pitchOffset = 0
  }

  const moveCameraBy = (forward: number, strafe: number) => {
    const rig = rigRef.current
    const forwardVec = new THREE.Vector3(
      Math.sin(rig.yawOffset),
      0,
      -Math.cos(rig.yawOffset),
    ).normalize()
    const rightVec = new THREE.Vector3(
      Math.cos(rig.yawOffset),
      0,
      Math.sin(rig.yawOffset),
    ).normalize()

    rig.targetPos.addScaledVector(forwardVec, forward)
    rig.targetPos.addScaledVector(rightVec, strafe)
    rig.targetPos.x = THREE.MathUtils.clamp(rig.targetPos.x, -rig.roomHalfW + 1.2, rig.roomHalfW - 1.2)
    rig.targetPos.z = THREE.MathUtils.clamp(rig.targetPos.z, rig.minZ, rig.maxZ)
    rig.targetPos.y = THREE.MathUtils.clamp(rig.targetPos.y, 1.35, 9.5)
  }

  // Fly camera to activeSeat when selected/changed
  useEffect(() => {
    if (!activeSeat) return
    const entry = seatPosMapRef.current.get(activeSeat.seatId)
    if (!entry) return
    setIsSeatedView(true)
    rigRef.current.targetPos.set(entry.pos.x, entry.pos.y + 1.18, entry.pos.z - 0.12)
    rigRef.current.targetLook.set(0, 3.2, -11.5)
    rigRef.current.yawOffset = 0
    rigRef.current.pitchOffset = 0
  }, [activeSeat])

  // Keyboard navigation (WASD / Arrow keys / Escape)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement | null)?.tagName
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return
      const key = e.key.toLowerCase()
      if (['w', 'a', 's', 'd', 'arrowup', 'arrowdown', 'arrowleft', 'arrowright'].includes(key)) {
        rigRef.current.keys.add(key)
      } else if (key === 'escape') {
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
  }, [overviewEye])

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
    scene.fog = new THREE.FogExp2(0x090b12, 0.014)

    const camera = new THREE.PerspectiveCamera(58, width / height, 0.1, 120)
    camera.position.copy(overviewEye)
    rigRef.current.targetPos.copy(overviewEye)

    const currentCamPos = camera.position.clone()
    const currentLookAt = new THREE.Vector3(0, 2.5, -10.5)

    // Warm, balanced cinema lighting (house lights + screen bounce)
    const ambientLight = new THREE.AmbientLight(0xd6deff, 0.85)
    scene.add(ambientLight)

    const warmHouseLight = new THREE.DirectionalLight(0xffdfb8, 1.35)
    warmHouseLight.position.set(0, 13, 8)
    scene.add(warmHouseLight)

    const rearFillLight = new THREE.DirectionalLight(0x88a4e6, 0.55)
    rearFillLight.position.set(0, 6, -12)
    scene.add(rearFillLight)

    const screenBounceLight = new THREE.PointLight(0xffe0c2, 5.5, 42, 1.3)
    screenBounceLight.position.set(0, 3.8, -8.5)
    scene.add(screenBounceLight)

    // Auditorium dimensions
    const roomWidth = Math.max(20, maxColumn * 1.15 + 8)
    const roomDepth = Math.max(28, rowsOrder.length * 1.45 + 16)
    rigRef.current.roomHalfW = roomWidth / 2
    rigRef.current.minZ = -8.5
    rigRef.current.maxZ = roomDepth / 2 + 2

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

    const baseFloor = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomDepth + 8), floorMat)
    baseFloor.rotation.x = -Math.PI / 2
    baseFloor.position.set(0, -0.05, 1)
    scene.add(baseFloor)

    // Side walls + acoustic ribbed panels + warm wall sconces
    const leftWall = new THREE.Mesh(new THREE.PlaneGeometry(roomDepth + 8, 12.5), wallMat)
    leftWall.rotation.y = Math.PI / 2
    leftWall.position.set(-roomWidth / 2, 5.8, 1)
    scene.add(leftWall)

    const rightWall = new THREE.Mesh(new THREE.PlaneGeometry(roomDepth + 8, 12.5), wallMat)
    rightWall.rotation.y = -Math.PI / 2
    rightWall.position.set(roomWidth / 2, 5.8, 1)
    scene.add(rightWall)

    const backWall = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, 12.5), wallMat)
    backWall.rotation.y = Math.PI
    backWall.position.set(0, 5.8, roomDepth / 2 + 4)
    scene.add(backWall)

    const ceiling = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomDepth + 8), wallMat)
    ceiling.rotation.x = Math.PI / 2
    ceiling.position.set(0, 11.8, 1)
    scene.add(ceiling)

    // Acoustic wall panels & warm amber sconces (Codrops-style architectural warmth)
    const panelGeo = new THREE.BoxGeometry(0.18, 7.2, 2.2)
    const sconceMat = new THREE.MeshBasicMaterial({ color: 0xffb703 })
    const sconceGeo = new THREE.BoxGeometry(0.12, 1.3, 0.14)

    for (let z = -8; z <= roomDepth / 2; z += 3.6) {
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
      new THREE.BoxGeometry(17.5, 0.55, 2.4),
      new THREE.MeshStandardMaterial({ color: 0x0e111b, roughness: 0.75 }),
    )
    stageMesh.position.set(0, 0.22, -10.8)
    scene.add(stageMesh)

    // Curved Cinema Screen (built with normal-facing curved plane so UVs are NEVER mirrored!)
    const screenCanvas = document.createElement('canvas')
    screenCanvas.width = 1280
    screenCanvas.height = 560
    const screenCtx = screenCanvas.getContext('2d')
    const screenTexture = new THREE.CanvasTexture(screenCanvas)
    screenTexture.colorSpace = THREE.SRGBColorSpace

    let loadedBgImg: HTMLImageElement | null = null
    const imgSrc = backdropUrl || posterUrl
    if (imgSrc) {
      const img = new Image()
      img.crossOrigin = 'anonymous'
      img.onload = () => {
        loadedBgImg = img
      }
      img.src = imgSrc
    }

    const screenGeo = new THREE.PlaneGeometry(16.8, 7.2, 36, 1)
    const posAttr = screenGeo.attributes.position
    for (let i = 0; i < posAttr.count; i++) {
      const vx = posAttr.getX(i)
      // Gentle concave cinema curve toward the audience (+Z)
      const curveZ = (vx * vx) * 0.012
      posAttr.setZ(i, curveZ)
    }
    screenGeo.computeVertexNormals()

    const screenMat = new THREE.MeshBasicMaterial({ map: screenTexture })
    const screenMesh = new THREE.Mesh(screenGeo, screenMat)
    screenMesh.position.set(0, 4.35, -11.4)
    scene.add(screenMesh)

    // Screen matte black surround frame
    const topMask = new THREE.Mesh(
      new THREE.BoxGeometry(17.4, 0.3, 0.3),
      new THREE.MeshStandardMaterial({ color: 0x050608 }),
    )
    topMask.position.set(0, 8.05, -11.2)
    scene.add(topMask)

    // Build curved tiered seating & plush rounded 3D seats
    const seatRecords: SeatMeshRecord[] = []
    const pickableMeshes: THREE.Object3D[] = []
    const meshToRecord = new Map<THREE.Object3D, SeatMeshRecord>()
    const posMap = new Map<number, { pos: THREE.Vector3; angle: number }>()

    const seatW = 0.58
    const seatGap = 0.92
    const rowGap = 1.28
    const stepRise = 0.34
    const firstRowZ = -5.2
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

      // Warm amber step edge lights along aisles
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
      // Subtle cinema arc curvature per seat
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

    // Pointer interaction (raycast + drag look + scroll dolly)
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
        rigRef.current.yawOffset = THREE.MathUtils.clamp(
          rigRef.current.yawOffset - dx * 0.0045,
          -1.6,
          1.6,
        )
        rigRef.current.pitchOffset = THREE.MathUtils.clamp(
          rigRef.current.pitchOffset + dy * 0.0035,
          -0.6,
          0.6,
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
      const delta = -Math.sign(e.deltaY) * 1.1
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
    }
    const resizeObs = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(onResize) : null
    resizeObs?.observe(container)

    let rafId = 0
    const clock = new THREE.Clock()

    const renderLoop = () => {
      rafId = window.requestAnimationFrame(renderLoop)
      const dt = Math.min(clock.getDelta(), 0.05)
      const elapsed = clock.elapsedTime
      const { selectedIds: sel, bestViewIds: best, trailerPlaying: playing, houseLightsDim: dim } =
        stateRef.current

      // Continuous WASD / Arrow key movement
      const keys = rigRef.current.keys
      const speed = 7.5 * dt
      if (keys.has('w') || keys.has('arrowup')) moveCameraBy(speed, 0)
      if (keys.has('s') || keys.has('arrowdown')) moveCameraBy(-speed, 0)
      if (keys.has('a') || keys.has('arrowleft')) moveCameraBy(0, -speed)
      if (keys.has('d') || keys.has('arrowright')) moveCameraBy(0, speed)

      // Screen canvas texture (un-mirrored!)
      if (screenCtx) {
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
          playing ? 'NOW PLAYING TRAILER PREVIEW' : `${formatCode} · CINEMA SCREEN`,
          screenCanvas.width / 2,
          screenCanvas.height * 0.44,
        )
        screenCtx.fillStyle = '#ffffff'
        screenCtx.font = '900 58px Inter, system-ui, sans-serif'
        screenCtx.fillText(movieTitle.toUpperCase(), screenCanvas.width / 2, screenCanvas.height * 0.57)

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
        screenTexture.needsUpdate = true
      }

      // House lights
      const targetAmbient = playing || dim ? 0.5 : 0.95
      const targetWarm = playing || dim ? 0.55 : 1.45
      ambientLight.intensity += (targetAmbient - ambientLight.intensity) * Math.min(1, dt * 4)
      warmHouseLight.intensity += (targetWarm - warmHouseLight.intensity) * Math.min(1, dt * 4)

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

      // Seat materials & cushion fold animation (folded up when empty, unfolded when selected/taken)
      for (const rec of seatRecords) {
        const isSel = sel.has(rec.seat.seatId)
        const isAvail = rec.seat.effectiveStatus === 'AVAILABLE'
        const isBest = best.has(rec.seat.seatId)
        const isHov = currentHovered?.seat.seatId === rec.seat.seatId

        const targetFold = isSel || !isAvail ? 0 : 0.85
        rec.cushionPivot.rotation.x += (targetFold - rec.cushionPivot.rotation.x) * Math.min(1, dt * 8)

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

      // Smooth camera interpolation + look-around yaw/pitch
      const rig = rigRef.current
      currentCamPos.lerp(rig.targetPos, Math.min(1, dt * 5.2))
      const rotatedLook = rig.targetLook.clone()
      rotatedLook.x = currentCamPos.x + Math.sin(rig.yawOffset) * 14
      rotatedLook.y = rig.targetLook.y + Math.sin(rig.pitchOffset) * 7
      rotatedLook.z = currentCamPos.z - Math.cos(rig.yawOffset) * 14
      currentLookAt.lerp(rotatedLook, Math.min(1, dt * 7))
      camera.position.copy(currentCamPos)
      camera.lookAt(currentLookAt)

      renderer.render(scene, camera)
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
      renderer.dispose()
    }
  }, [seats, rowsOrder, maxColumn, posterUrl, backdropUrl, movieTitle, formatCode, overviewEye])

  const activeMetrics = useMemo(() => {
    if (!activeSeat) return null
    const totalRows = Math.max(1, rowsOrder.length)
    const rowIdx = Math.max(0, rowsOrder.indexOf(activeSeat.row))
    const centerCol = (Math.max(1, maxColumn) + 1) / 2
    return computeSeatGeometry(rowIdx, totalRows, activeSeat.column - centerCol)
  }, [activeSeat, rowsOrder, maxColumn])

  return (
    <section
      aria-label="3D Cinema Seat Preview"
      className="relative overflow-hidden rounded-2xl border border-white/15 bg-[#090b12] text-white shadow-2xl"
    >
      {/* 3D WebGL Canvas Mount */}
      <div
        ref={mountRef}
        className="relative h-[400px] w-full sm:h-[480px] lg:h-[540px]"
      >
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

      {/* Embedded YouTube Trailer Player on Theatre Screen when Play Trailer is active */}
      {trailerPlaying && youtubeId && (
        <div className="pointer-events-auto absolute inset-x-0 top-14 bottom-16 z-20 mx-auto flex max-w-3xl items-center justify-center px-4">
          <div className="relative aspect-video w-full overflow-hidden rounded-xl border border-white/20 bg-black shadow-[0_0_80px_rgba(248,68,100,0.45)]">
            <iframe
              title={`${movieTitle} Trailer`}
              src={`https://www.youtube.com/embed/${youtubeId}?autoplay=1&rel=0&modestbranding=1`}
              allow="autoplay; encrypted-media; picture-in-picture"
              allowFullScreen
              className="h-full w-full border-0"
            />
            <button
              type="button"
              onClick={() => setTrailerPlaying(false)}
              className="absolute top-2.5 right-2.5 rounded-full bg-black/75 px-3 py-1 text-xs font-semibold text-white backdrop-blur-sm hover:bg-crimson"
            >
              Close Screen
            </button>
          </div>
        </div>
      )}

      {/* Top HUD */}
      <div className="pointer-events-none absolute inset-x-0 top-0 z-10 flex flex-wrap items-start justify-between gap-2 bg-gradient-to-b from-black/75 via-black/30 to-transparent p-4">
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

        {activeMetrics && (
          <div className="flex items-center gap-2 rounded-xl border border-white/15 bg-black/65 px-3 py-1.5 text-[11px] backdrop-blur-md">
            <span className="font-semibold text-amber-300">{activeMetrics.verdict}</span>
            <span className="text-white/50">·</span>
            <span className="text-white/85">{activeMetrics.distanceMeters.toFixed(1)}m from screen</span>
          </div>
        )}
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
      <div className="pointer-events-auto absolute right-4 bottom-16 z-20 flex flex-col items-center gap-1 rounded-2xl border border-white/15 bg-black/65 p-1.5 backdrop-blur-md">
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

      {/* Bottom Dock */}
      <div className="relative z-20 flex flex-wrap items-center justify-between gap-3 border-t border-white/10 bg-[#0c0f1a]/95 px-4 py-2.5 backdrop-blur-md">
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setTrailerPlaying((p) => !p)}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-bold transition-colors',
              trailerPlaying
                ? 'bg-crimson text-white'
                : 'bg-white/10 text-white hover:bg-white/20',
            )}
          >
            <AppIcon name={trailerPlaying ? 'x' : 'play'} size={13} />
            <span>{trailerPlaying ? 'Stop Trailer' : 'Play Trailer on Screen'}</span>
          </button>

          <button
            type="button"
            onClick={resetToOverview}
            className="inline-flex items-center gap-1.5 rounded-full border border-white/15 bg-white/5 px-3 py-1.5 text-xs font-semibold text-white hover:bg-white/15"
          >
            <span>↑ {isSeatedView ? 'Stand Up (Overview)' : 'Reset Overview'}</span>
          </button>
        </div>

        <div className="flex items-center gap-2">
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
