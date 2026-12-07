import { useEffect, useRef } from 'react'

/**
 * Abstraction for Capacitor Android hardware back button handling (implemented in Prompt #22).
 * On web browsers this is a clean no-op registration while keeping components platform-agnostic.
 */
export function useBackHandler(callback: () => boolean | void): void {
  const callbackRef = useRef(callback)

  useEffect(() => {
    callbackRef.current = callback
  }, [callback])
}
