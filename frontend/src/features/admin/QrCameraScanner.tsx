import jsQR from 'jsqr'
import { useEffect, useRef, useState } from 'react'
import { Button } from '../../components/ui/Button'
import { prepareScannerCameraAccess } from '../../platform'

interface BarcodeDetectorLike {
  detect: (source: ImageBitmapSource) => Promise<Array<{ rawValue?: string }>>
}

interface WindowWithBarcodeDetector extends Window {
  BarcodeDetector?: new (options?: { formats?: string[] }) => BarcodeDetectorLike
}

export interface QrCameraScannerProps {
  onResult: (payload: string) => void
  onError?: (message: string) => void
  enabled?: boolean
  cooldownMs?: number
}

type CameraStatus = 'idle' | 'starting' | 'active' | 'denied' | 'unavailable' | 'error'

function mapCameraError(err: unknown): { status: CameraStatus; message: string } {
  if (err && typeof err === 'object' && 'name' in err) {
    const name = String((err as { name: unknown }).name)
    if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
      return {
        status: 'denied',
        message:
          'Camera permission was denied. Allow camera access in browser/device settings and retry, or use manual QR paste.',
      }
    }
    if (
      name === 'NotFoundError' ||
      name === 'DevicesNotFoundError' ||
      name === 'NotReadableError'
    ) {
      return {
        status: 'unavailable',
        message:
          'No accessible camera device detected. Connect a camera or use the manual QR paste / USB scanner box.',
      }
    }
  }
  return {
    status: 'error',
    message: 'Unable to start camera stream. Use manual QR paste or USB scanner input instead.',
  }
}

/**
 * Self-contained camera QR scanner supporting native BarcodeDetector with pure-JS
 * jsQR canvas fallback for WebViews. Never persists scanned payloads beyond an
 * in-memory cooldown map and always stops all media tracks on stop/unmount.
 */
export function QrCameraScanner({
  onResult,
  onError,
  enabled = false,
  cooldownMs = 3000,
}: QrCameraScannerProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const canvasRef = useRef<HTMLCanvasElement | null>(null)
  const streamRef = useRef<MediaStream | null>(null)
  const timerRef = useRef<number | null>(null)
  const lastScanRef = useRef<{ payload: string; atMs: number } | null>(null)
  const onResultRef = useRef(onResult)
  const onErrorRef = useRef(onError)

  const [cameraStatus, setCameraStatus] = useState<CameraStatus>('idle')
  const [statusMessage, setStatusMessage] = useState<string | null>(null)
  const [retryToken, setRetryToken] = useState(0)

  useEffect(() => {
    onResultRef.current = onResult
  }, [onResult])

  useEffect(() => {
    onErrorRef.current = onError
  }, [onError])

  useEffect(() => {
    const stopCamera = () => {
      if (timerRef.current !== null) {
        window.clearInterval(timerRef.current)
        timerRef.current = null
      }
      if (streamRef.current) {
        for (const track of streamRef.current.getTracks()) {
          track.stop()
        }
        streamRef.current = null
      }
      if (videoRef.current) {
        videoRef.current.srcObject = null
      }
    }

    if (!enabled) {
      stopCamera()
      lastScanRef.current = null
      Promise.resolve().then(() => {
        setCameraStatus('idle')
        setStatusMessage(null)
      })
      return stopCamera
    }

    let cancelled = false

    const emitDecoded = (raw: string) => {
      const cleaned = raw.trim()
      if (!cleaned) return
      const now = Date.now()
      const last = lastScanRef.current
      if (last && last.payload === cleaned && now - last.atMs < cooldownMs) {
        return
      }
      lastScanRef.current = { payload: cleaned, atMs: now }
      onResultRef.current(cleaned)
    }

    const start = async () => {
      setCameraStatus('starting')
      setStatusMessage(null)

      const permCheck = await prepareScannerCameraAccess()
      if (cancelled) return
      if (!permCheck.allowed) {
        const msg =
          permCheck.message ??
          'Camera permission denied or unavailable. Use manual QR paste or USB keyboard-wedge input.'
        setCameraStatus(permCheck.state === 'denied' ? 'denied' : 'unavailable')
        setStatusMessage(msg)
        onErrorRef.current?.(msg)
        return
      }

      const mediaDevices = navigator.mediaDevices
      if (!mediaDevices || typeof mediaDevices.getUserMedia !== 'function') {
        const msg =
          'Camera API unavailable on this browser/device. Use the manual QR paste or USB keyboard-wedge input.'
        setCameraStatus('unavailable')
        setStatusMessage(msg)
        onErrorRef.current?.(msg)
        return
      }

      try {
        const stream = await mediaDevices.getUserMedia({
          video: { facingMode: { ideal: 'environment' } },
          audio: false,
        })
        if (cancelled) {
          for (const track of stream.getTracks()) {
            track.stop()
          }
          return
        }
        streamRef.current = stream
        if (videoRef.current) {
          videoRef.current.srcObject = stream
          if (typeof videoRef.current.play === 'function') {
            await videoRef.current.play().catch(() => undefined)
          }
        }
        setCameraStatus('active')

        const DetectorCtor = (window as WindowWithBarcodeDetector).BarcodeDetector
        const detector = DetectorCtor ? new DetectorCtor({ formats: ['qr_code'] }) : null

        timerRef.current = window.setInterval(() => {
          const video = videoRef.current
          if (!video || cancelled) return

          if (detector) {
            void detector
              .detect(video)
              .then((codes) => {
                const hit = codes.find((c) => typeof c.rawValue === 'string' && c.rawValue.trim())
                if (hit?.rawValue) {
                  emitDecoded(hit.rawValue)
                }
              })
              .catch(() => {
                // Fall back on next tick via jsQR below if native detect rejects
              })
            return
          }

          const width = video.videoWidth || 320
          const height = video.videoHeight || 240
          if (width <= 0 || height <= 0) return

          const canvas = canvasRef.current
          if (!canvas) return
          if (canvas.width !== width) canvas.width = width
          if (canvas.height !== height) canvas.height = height
          const ctx = canvas.getContext('2d')
          if (!ctx) return

          ctx.drawImage(video, 0, 0, width, height)
          const imageData = ctx.getImageData(0, 0, width, height)
          const decoded = jsQR(imageData.data, width, height, {
            inversionAttempts: 'dontInvert',
          })
          if (decoded?.data) {
            emitDecoded(decoded.data)
          }
        }, 250)
      } catch (err) {
        if (cancelled) return
        const mapped = mapCameraError(err)
        setCameraStatus(mapped.status)
        setStatusMessage(mapped.message)
        onErrorRef.current?.(mapped.message)
      }
    }

    void start()

    return () => {
      cancelled = true
      stopCamera()
    }
  }, [cooldownMs, enabled, retryToken])

  return (
    <div className="space-y-2 rounded-xl border border-border bg-canvas/50 p-3">
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
        <span className="font-semibold text-text-primary">
          Camera Preview (
          {cameraStatus === 'active'
            ? 'Scanning…'
            : cameraStatus === 'starting'
              ? 'Initializing camera…'
              : cameraStatus === 'denied'
                ? 'Permission Denied'
                : cameraStatus === 'unavailable'
                  ? 'Camera Unavailable'
                  : cameraStatus === 'error'
                    ? 'Camera Error'
                    : 'Stopped'}
          )
        </span>
        {(cameraStatus === 'denied' || cameraStatus === 'error') && (
          <Button size="sm" variant="secondary" onClick={() => setRetryToken((t) => t + 1)}>
            Retry Camera
          </Button>
        )}
      </div>

      <div className="relative flex min-h-48 items-center justify-center overflow-hidden rounded-lg border border-border bg-slate-header/95">
        <video
          ref={videoRef}
          muted
          playsInline
          aria-label="Live QR camera feed"
          className={cameraStatus === 'active' ? 'h-56 w-full object-cover' : 'hidden'}
        />
        <canvas ref={canvasRef} className="hidden" aria-hidden="true" />
        {cameraStatus !== 'active' && (
          <p className="max-w-sm px-4 text-center text-xs text-text-inverse/85">
            {statusMessage ??
              (enabled
                ? 'Requesting camera permission…'
                : 'Click "Start Camera" to scan M-Ticket QR passes cleanly.')}
          </p>
        )}
      </div>
    </div>
  )
}
