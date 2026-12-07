import type { PluginListenerHandle } from '@capacitor/core'
import { useEffect, useRef } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useToast } from '../app/toast-context'
import { dispatchRegisteredBackHandlers } from '../hooks/useBackHandler'
import { isNative } from './platform'

const EXIT_CONFIRM_WINDOW_MS = 2000

export interface CapacitorAppPluginLike {
  addListener: (
    eventName: 'backButton',
    listener: (event: { canGoBack: boolean }) => void,
  ) => Promise<PluginListenerHandle>
  exitApp: () => Promise<void>
}

export interface CapacitorBackHandlerProps {
  nativeOverride?: boolean
  appPlugin?: CapacitorAppPluginLike
}

export function CapacitorBackHandler({
  nativeOverride,
  appPlugin,
}: CapacitorBackHandlerProps) {
  const navigate = useNavigate()
  const location = useLocation()
  const { showToast } = useToast()

  const pathnameRef = useRef(location.pathname)
  const lastRootBackMsRef = useRef<number | null>(null)
  const listenerRegisteredRef = useRef(false)

  useEffect(() => {
    pathnameRef.current = location.pathname
    if (location.pathname !== '/') {
      lastRootBackMsRef.current = null
    }
  }, [location.pathname])

  const native = nativeOverride ?? isNative()

  useEffect(() => {
    if (!native || listenerRegisteredRef.current) {
      return
    }

    listenerRegisteredRef.current = true
    let active = true
    let listenerHandle: PluginListenerHandle | null = null

    const attach = async () => {
      try {
        const plugin: CapacitorAppPluginLike =
          appPlugin ?? (await import('@capacitor/app')).App
        if (!active) return

        const handle = await plugin.addListener('backButton', ({ canGoBack }) => {
          // 1. LIFO modal/drawer/bottom-sheet interceptor wins first
          if (dispatchRegisteredBackHandlers()) {
            return
          }

          // 2. Non-root routes pop React Router history cleanly
          if (pathnameRef.current !== '/') {
            if (canGoBack) {
              navigate(-1)
            } else {
              navigate('/', { replace: true })
            }
            return
          }

          // 3. Root route '/': double-tap back within 2 seconds exits the app
          const now = Date.now()
          if (
            lastRootBackMsRef.current !== null &&
            now - lastRootBackMsRef.current <= EXIT_CONFIRM_WINDOW_MS
          ) {
            lastRootBackMsRef.current = null
            void plugin.exitApp()
            return
          }

          lastRootBackMsRef.current = now
          showToast({
            title: 'Press back again to exit',
            variant: 'info',
            durationMs: EXIT_CONFIRM_WINDOW_MS,
          })
        })

        if (!active) {
          await handle.remove()
          return
        }
        listenerHandle = handle
      } catch {
        // Safe no-op when @capacitor/app plugin is unavailable
      }
    }

    void attach()

    return () => {
      active = false
      listenerRegisteredRef.current = false
      if (listenerHandle) {
        void listenerHandle.remove()
        listenerHandle = null
      }
    }
  }, [appPlugin, native, navigate, showToast])

  return null
}
