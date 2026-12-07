import { useEffect, useRef } from 'react'

export type BackHandlerCallback = () => boolean | void

interface RegisteredBackHandler {
  id: number
  invoke: () => boolean
}

let nextHandlerId = 1
const registeredHandlers: RegisteredBackHandler[] = []

export function registerBackHandler(invoke: () => boolean): () => void {
  const id = nextHandlerId++
  registeredHandlers.push({ id, invoke })
  return () => {
    const index = registeredHandlers.findIndex((entry) => entry.id === id)
    if (index !== -1) {
      registeredHandlers.splice(index, 1)
    }
  }
}

/**
 * Invokes registered handlers in strict LIFO order (last registered wins).
 * Returns true if any handler handled and consumed the back press.
 */
export function dispatchRegisteredBackHandlers(): boolean {
  for (let i = registeredHandlers.length - 1; i >= 0; i -= 1) {
    const handled = registeredHandlers[i].invoke()
    if (handled) {
      return true
    }
  }
  return false
}

export function getRegisteredBackHandlerCount(): number {
  return registeredHandlers.length
}

/**
 * Registers a LIFO back-button interceptor consumed by Capacitor Android's hardware back button.
 * On web browsers without native back events, this remains inert with zero side effects.
 */
export function useBackHandler(callback: BackHandlerCallback): void {
  const callbackRef = useRef(callback)

  useEffect(() => {
    callbackRef.current = callback
  }, [callback])

  useEffect(() => {
    return registerBackHandler(() => callbackRef.current() === true)
  }, [])
}
