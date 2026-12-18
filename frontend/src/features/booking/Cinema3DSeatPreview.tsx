import { useEffect, useMemo, useRef, useState } from 'react'
import * as THREE from 'three'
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
  cushionMat: THREE.MeshStandardMaterial
  backMat: THREE.MeshStandardMaterial
  pos: THREE.Vector3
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
  const [houseLightsDim, setHouseLightsDim] = useState(true)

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

  // Camera target ref so React state updates smoothly fly the 3D camera
  const cameraTargetRef = useRef<{
    pos: THREE.Vector3
    lookAt: THREE.Vector3
    yawOffset: number
    pitchOffset: number
  }>({
    pos: new THREE.Vector3(0, 7.2, 13.5),
    lookAt: new THREE.Vector3(0, 2.2, -10.5),
    yawOffset: 0,
    pitchOffset: 0,
  })

  const seatPosMapRef = useRef<Map<number, THREE.Vector3>>(new Map())

  const resetToOverview = () => {
    setIsSeatedView(false)
    cameraTargetRef.current = {
      pos: new THREE.Vector3(0, 7.4, Math.max(12, rowsOrder.length * 0.95 + 5)),
      lookAt: new THREE.Vector3(0, 2.2, -10.5),
      yawOffset: 0,
      pitchOffset: 0,
    }
  }

  // Fly camera to activeSeat when selected/changed
  useEffect(() => {
    if (!activeSeat) return
    const pos = seatPosMapRef.current.get(activeSeat.seatId)
    if (!pos) return
    setIsSeatedView(true)
    cameraTargetRef.current = {
      pos: new THREE.Vector3(pos.x, pos.y + 1.15, pos.z - 0.15),
      lookAt: new THREE.Vector3(0, 3.1, -11.5),
      yawOffset: 0,
      pitchOffset: 0,
    }
  }, [activeSeat])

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
    renderer.toneMappingExposure = 1.15
    container.innerHTML = ''
    container.appendChild(renderer.domElement)

    const scene = new THREE.Scene()
    scene.background = new THREE.Color(0x04050a)
    scene.fog = new THREE.FogExp2(0x04050a, 0.022)

    const camera = new THREE.PerspectiveCamera(58, width / height, 0.1, 100)
    const overviewZ = Math.max(12, rowsOrder.length * 0.95 + 5)
    camera.position.set(0, 7.4, overviewZ)
    cameraTargetRef.current.pos.set(0, 7.4, overviewZ)

    const currentCamPos = camera.position.clone()
    const currentLookAt = new THREE.Vector3(0, 2.2, -10.5)

    // Lighting
    const ambientLight = new THREE.AmbientLight(0x8fa4d4, 0.65)
    scene.add(ambientLight)

    const ceilingLight = new THREE.DirectionalLight(0xffe6cc, 0.95)
    ceilingLight.position.set(0, 14, 6)
    scene.add(ceilingLight)

    const screenBounceLight = new THREE.PointLight(0xff4d6d, 4.5, 38, 1.4)
    screenBounceLight.position.set(0, 3.6, -9.2)
    scene.add(screenBounceLight)

    // Auditorium floor & walls
    const roomWidth = Math.max(18, maxColumn * 1.15 + 6)
    const roomDepth = Math.max(24, rowsOrder.length * 1.3 + 14)

    const wallMat = new THREE.MeshStandardMaterial({
      color: 0x0c0f18,
      roughness: 0.88,
      metalness: 0.1,
    })
    const floorMat = new THREE.MeshStandardMaterial({
      color: 0x090b12,
      roughness: 0.9,
      metalness: 0.05,
    })

    const baseFloor = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomDepth), floorMat)
    baseFloor.rotation.x = -Math.PI / 2
    baseFloor.position.set(0, -0.1, 0)
    scene.add(baseFloor)

    // Acoustic side walls
    const leftWall = new THREE.Mesh(new THREE.PlaneGeometry(roomDepth, 12), wallMat)
    leftWall.rotation.y = Math.PI / 2
    leftWall.position.set(-roomWidth / 2, 5.5, 0)
    scene.add(leftWall)

    const rightWall = new THREE.Mesh(new THREE.PlaneGeometry(roomDepth, 12), wallMat)
    rightWall.rotation.y = -Math.PI / 2
    rightWall.position.set(roomWidth / 2, 5.5, 0)
    scene.add(rightWall)

    const ceiling = new THREE.Mesh(new THREE.PlaneGeometry(roomWidth, roomDepth), wallMat)
    ceiling.rotation.x = Math.PI / 2
    ceiling.position.set(0, 11, 0)
    scene.add(ceiling)

    // Wall cove accent strips
    const stripGeo = new THREE.BoxGeometry(0.08, 0.12, roomDepth - 4)
    const stripMat = new THREE.MeshBasicMaterial({ color: 0xf84464 })
    const leftStrip = new THREE.Mesh(stripGeo, stripMat)
    leftStrip.position.set(-roomWidth / 2 + 0.08, 4.2, -1)
    scene.add(leftStrip)
    const rightStrip = new THREE.Mesh(stripGeo, stripMat)
    rightStrip.position.set(roomWidth / 2 - 0.08, 4.2, -1)
    scene.add(rightStrip)

    // Curved Cinema Screen
    const screenCanvas = document.createElement('canvas')
    screenCanvas.width = 1024
    screenCanvas.height = 480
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

    const screenGeo = new THREE.CylinderGeometry(16, 16, 6.8, 40, 1, true, Math.PI * 0.82, Math.PI * 0.36)
    const screenMat = new THREE.MeshBasicMaterial({
      map: screenTexture,
      side: THREE.BackSide,
    })
    const screenMesh = new THREE.Mesh(screenGeo, screenMat)
    screenMesh.position.set(0, 3.8, 4.2)
    scene.add(screenMesh)

    // Screen frame bezel
    const bezelMesh = new THREE.Mesh(
      new THREE.BoxGeometry(17.6, 0.35, 0.5),
      new THREE.MeshStandardMaterial({ color: 0x050608, roughness: 0.5 }),
    )
    bezelMesh.position.set(0, 0.25, -11.5)
    scene.add(bezelMesh)

    // Build stepped tiers & 3D seats
    const seatRecords: SeatMeshRecord[] = []
    const pickableMeshes: THREE.Object3D[] = []
    const meshToRecord = new Map<THREE.Object3D, SeatMeshRecord>()
    const posMap = new Map<number, THREE.Vector3>()

    const seatW = 0.62
    const seatGap = 0.94
    const rowGap = 1.24
    const stepRise = 0.32
    const firstRowZ = -5.4
    const centerCol = (Math.max(1, maxColumn) + 1) / 2

    const cushionGeo = new THREE.BoxGeometry(seatW, 0.16, 0.52)
    const backGeo = new THREE.BoxGeometry(seatW, 0.62, 0.14)
    const armGeo = new THREE.BoxGeometry(0.08, 0.24, 0.44)
    const armMat = new THREE.MeshStandardMaterial({ color: 0x181c28, roughness: 0.6 })
    const tierStepMat = new THREE.MeshStandardMaterial({ color: 0x111522, roughness: 0.85 })
    const aisleLightMat = new THREE.MeshBasicMaterial({ color: 0xffb703 })

    rowsOrder.forEach((_, rIdx) => {
      const y = rIdx * stepRise
      const z = firstRowZ + rIdx * rowGap
      const riser = new THREE.Mesh(new THREE.BoxGeometry(roomWidth - 1.2, Math.max(0.15, y + 0.15), rowGap), tierStepMat)
      riser.position.set(0, (y - 0.15) / 2, z)
      scene.add(riser)

      // Subtle step aisle indicator dots
      const dotGeo = new THREE.BoxGeometry(0.18, 0.04, 0.08)
      const leftDot = new THREE.Mesh(dotGeo, aisleLightMat)
      leftDot.position.set(-((maxColumn * seatGap) / 2 + 0.7), y + 0.03, z - 0.45)
      scene.add(leftDot)
      const rightDot = new THREE.Mesh(dotGeo, aisleLightMat)
      rightDot.position.set((maxColumn * seatGap) / 2 + 0.7, y + 0.03, z - 0.45)
      scene.add(rightDot)
    })

    for (const seat of seats) {
      const rIdx = Math.max(0, rowsOrder.indexOf(seat.row))
      const x = (seat.column - centerCol) * seatGap
      const y = rIdx * stepRise
      const z = firstRowZ + rIdx * rowGap

      const seatGroup = new THREE.Group()
      seatGroup.position.set(x, y, z)

      const cushionMat = new THREE.MeshStandardMaterial({ color: 0x2a3552, roughness: 0.55 })
      const backMat = new THREE.MeshStandardMaterial({ color: 0x334163, roughness: 0.5 })

      const cushion = new THREE.Mesh(cushionGeo, cushionMat)
      cushion.position.set(0, 0.34, 0)
      const backrest = new THREE.Mesh(backGeo, backMat)
      backrest.position.set(0, 0.68, 0.21)
      backrest.rotation.x = 0.12
      const leftArm = new THREE.Mesh(armGeo, armMat)
      leftArm.position.set(-seatW / 2 - 0.03, 0.48, 0.04)
      const rightArm = new THREE.Mesh(armGeo, armMat)
      rightArm.position.set(seatW / 2 + 0.03, 0.48, 0.04)

      seatGroup.add(cushion, backrest, leftArm, rightArm)
      scene.add(seatGroup)

      const record: SeatMeshRecord = {
        seat,
        group: seatGroup,
        cushionMat,
        backMat,
        pos: new THREE.Vector3(x, y, z),
      }
      seatRecords.push(record)
      posMap.set(seat.seatId, record.pos)

      for (const child of [cushion, backrest]) {
        pickableMeshes.push(child)
        meshToRecord.set(child, record)
      }
    }
    seatPosMapRef.current = posMap

    // Pointer interaction (raycast + drag look)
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
        cameraTargetRef.current.yawOffset = THREE.MathUtils.clamp(
          cameraTargetRef.current.yawOffset - dx * 0.004,
          -0.65,
          0.65,
        )
        cameraTargetRef.current.pitchOffset = THREE.MathUtils.clamp(
          cameraTargetRef.current.pitchOffset + dy * 0.003,
          -0.35,
          0.35,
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

      // Update screen canvas texture
      if (screenCtx) {
        screenCtx.fillStyle = '#070911'
        screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)

        if (loadedBgImg) {
          const zoom = playing ? 1.06 + Math.sin(elapsed * 0.45) * 0.05 : 1.02
          const sw = screenCanvas.width * zoom
          const sh = screenCanvas.height * zoom
          const sx = (screenCanvas.width - sw) / 2
          const sy = (screenCanvas.height - sh) / 2
          screenCtx.globalAlpha = playing ? 0.92 : 0.72
          screenCtx.drawImage(loadedBgImg, sx, sy, sw, sh)
          screenCtx.globalAlpha = 1
        }

        const grad = screenCtx.createLinearGradient(0, 0, 0, screenCanvas.height)
        grad.addColorStop(0, 'rgba(6,8,16,0.25)')
        grad.addColorStop(1, 'rgba(6,8,16,0.85)')
        screenCtx.fillStyle = grad
        screenCtx.fillRect(0, 0, screenCanvas.width, screenCanvas.height)

        screenCtx.textAlign = 'center'
        screenCtx.fillStyle = '#ff4d6d'
        screenCtx.font = 'bold 20px Inter, system-ui, sans-serif'
        screenCtx.fillText(
          playing ? 'NOW PLAYING TRAILER PREVIEW' : `${formatCode} · CINEMA SCREEN`,
          screenCanvas.width / 2,
          screenCanvas.height * 0.44,
        )
        screenCtx.fillStyle = '#ffffff'
        screenCtx.font = '900 52px Inter, system-ui, sans-serif'
        screenCtx.fillText(movieTitle.toUpperCase(), screenCanvas.width / 2, screenCanvas.height * 0.56)

        if (playing) {
          const pulseAlpha = 0.55 + Math.sin(elapsed * 4) * 0.25
          screenBounceLight.intensity = 5.5 + Math.sin(elapsed * 3.5) * 2.0
          screenBounceLight.color.setHSL((elapsed * 0.08) % 1, 0.75, 0.58)
          screenCtx.fillStyle = `rgba(255,255,255,${pulseAlpha})`
          screenCtx.font = '600 18px Inter, system-ui, sans-serif'
          screenCtx.fillText(
            'Enjoying trailer perspective from your selected seat',
            screenCanvas.width / 2,
            screenCanvas.height * 0.66,
          )
        } else {
          screenBounceLight.intensity = dim ? 3.2 : 1.8
          screenBounceLight.color.setHex(0xf84464)
        }
        screenTexture.needsUpdate = true
      }

      // House lights
      const targetAmbient = playing || dim ? 0.45 : 1.05
      const targetCeiling = playing || dim ? 0.55 : 1.35
      ambientLight.intensity += (targetAmbient - ambientLight.intensity) * Math.min(1, dt * 4)
      ceilingLight.intensity += (targetCeiling - ceilingLight.intensity) * Math.min(1, dt * 4)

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

      // Seat materials
      for (const rec of seatRecords) {
        const isSel = sel.has(rec.seat.seatId)
        const isAvail = rec.seat.effectiveStatus === 'AVAILABLE'
        const isBest = best.has(rec.seat.seatId)
        const isHov = currentHovered?.seat.seatId === rec.seat.seatId

        if (isSel) {
          rec.cushionMat.color.setHex(0xf84464)
          rec.backMat.color.setHex(0xff5c7a)
          rec.cushionMat.emissive.setHex(0x660b1d)
          rec.backMat.emissive.setHex(0x660b1d)
        } else if (!isAvail) {
          rec.cushionMat.color.setHex(0x161924)
          rec.backMat.color.setHex(0x1b1f2c)
          rec.cushionMat.emissive.setHex(0x000000)
          rec.backMat.emissive.setHex(0x000000)
        } else if (isHov) {
          rec.cushionMat.color.setHex(0x10b981)
          rec.backMat.color.setHex(0x34d399)
          rec.cushionMat.emissive.setHex(0x064e3b)
          rec.backMat.emissive.setHex(0x064e3b)
        } else if (isBest) {
          rec.cushionMat.color.setHex(0x3a4a70)
          rec.backMat.color.setHex(0x4b5f8f)
          rec.cushionMat.emissive.setHex(0x2a1f04)
          rec.backMat.emissive.setHex(0x2a1f04)
        } else {
          rec.cushionMat.color.setHex(0x28334e)
          rec.backMat.color.setHex(0x344263)
          rec.cushionMat.emissive.setHex(0x000000)
          rec.backMat.emissive.setHex(0x000000)
        }
      }

      // Smooth camera fly-to
      const tgt = cameraTargetRef.current
      currentCamPos.lerp(tgt.pos, Math.min(1, dt * 4.5))
      const rotatedLook = tgt.lookAt.clone()
      rotatedLook.x += Math.sin(tgt.yawOffset) * 9
      rotatedLook.y += Math.sin(tgt.pitchOffset) * 5
      currentLookAt.lerp(rotatedLook, Math.min(1, dt * 6))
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
      window.removeEventListener('pointerup', onPointerUp)
      renderer.domElement.removeEventListener('pointerleave', onPointerLeave)
      renderer.dispose()
    }
  }, [seats, rowsOrder, maxColumn, posterUrl, backdropUrl, movieTitle, formatCode])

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
      className="relative overflow-hidden rounded-2xl border border-white/15 bg-[#04050a] text-white shadow-2xl"
    >
      {/* 3D WebGL Canvas Mount */}
      <div
        ref={mountRef}
        className="relative h-[380px] w-full sm:h-[460px] lg:h-[520px]"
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
      <div className="pointer-events-none absolute inset-x-0 top-0 z-10 flex flex-wrap items-start justify-between gap-2 bg-gradient-to-b from-black/80 via-black/35 to-transparent p-4">
        <div className="space-y-0.5">
          <div className="flex items-center gap-2">
            <span className="inline-flex items-center gap-1 rounded-full bg-crimson/90 px-2.5 py-0.5 text-[10px] font-bold uppercase tracking-wider text-white">
              3D Cinema Preview
            </span>
            <span className="text-xs font-medium text-white/75">
              {theaterName} · {screenName}
            </span>
          </div>
          <p className="text-sm font-bold text-white">
            {isSeatedView && activeSeat
              ? `Seated View: ${activeSeat.label} (${activeSeat.categoryName})`
              : 'Auditorium Overview — Click any seat in 3D or on the map below'}
          </p>
        </div>

        {activeMetrics && (
          <div className="flex items-center gap-2 rounded-xl border border-white/15 bg-black/60 px-3 py-1.5 text-[11px] backdrop-blur-md">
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

      {/* Bottom Codrops-inspired Dock */}
      <div className="relative z-20 flex flex-wrap items-center justify-between gap-3 border-t border-white/10 bg-[#080a12]/95 px-4 py-2.5 backdrop-blur-md">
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

          {isSeatedView && (
            <button
              type="button"
              onClick={resetToOverview}
              className="inline-flex items-center gap-1.5 rounded-full border border-white/15 bg-white/5 px-3 py-1.5 text-xs font-semibold text-white hover:bg-white/15"
            >
              <span>↑ Stand Up (Overview)</span>
            </button>
          )}
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setHouseLightsDim((d) => !d)}
            className="rounded-full border border-white/15 bg-white/5 px-3 py-1 text-[11px] font-medium text-white/80 hover:bg-white/15"
          >
            {houseLightsDim ? 'Lights: Dim' : 'Lights: Bright'}
          </button>
          <span className="hidden text-[11px] text-white/55 sm:inline">
            Drag to look around · Click seat to select &amp; sit
          </span>
        </div>
      </div>
    </section>
  )
}
