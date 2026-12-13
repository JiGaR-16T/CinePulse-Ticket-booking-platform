export interface YoupiModalResult {
  status?: string
  order_id?: string
  amount_received?: number
  utr?: string
  reason?: string
}

export interface OpenYoupiCheckoutOptions {
  portalUrl: string
  checkoutUrl: string
  paymentId: string
  orderId: string
  amount: number
  name: string
  description: string
  onObserved?: (result: YoupiModalResult) => void
  onFailed?: (result: YoupiModalResult) => void
  onExpired?: (result: YoupiModalResult) => void
  onCancelled?: (result: YoupiModalResult) => void
  onClose?: () => void
}

interface YoupiGlobalSdk {
  pay: (opts: Record<string, unknown>) => Promise<{ close?: () => void }> | { close?: () => void }
}

declare global {
  interface Window {
    Youpi?: YoupiGlobalSdk
  }
}

const loadedScripts = new Map<string, Promise<YoupiGlobalSdk>>()

function normalizeBaseUrl(url: string): string {
  return url.trim().replace(/\/+$/, '')
}

/**
 * Dynamically loads YouPI PG's universal checkout script (`youpi.js`) from the configured portal origin.
 */
export function loadYoupiSdk(portalUrl: string): Promise<YoupiGlobalSdk> {
  if (typeof window === 'undefined') {
    return Promise.reject(new Error('YouPI SDK requires a browser environment'))
  }
  if (window.Youpi && typeof window.Youpi.pay === 'function') {
    return Promise.resolve(window.Youpi)
  }

  const base = normalizeBaseUrl(portalUrl || import.meta.env.VITE_YOUPI_PORTAL_URL || 'http://localhost:7000')
  const scriptSrc = `${base}/youpi.js`

  const existingPromise = loadedScripts.get(scriptSrc)
  if (existingPromise) {
    return existingPromise
  }

  const promise = new Promise<YoupiGlobalSdk>((resolve, reject) => {
    const existingTag = document.querySelector(`script[src="${scriptSrc}"]`) as HTMLScriptElement | null
    if (existingTag && window.Youpi && typeof window.Youpi.pay === 'function') {
      resolve(window.Youpi)
      return
    }

    const script = existingTag ?? document.createElement('script')
    script.src = scriptSrc
    script.async = true
    script.dataset.portalUrl = base

    const onLoad = () => {
      if (window.Youpi && typeof window.Youpi.pay === 'function') {
        resolve(window.Youpi)
      } else {
        loadedScripts.delete(scriptSrc)
        reject(new Error('YouPI checkout script loaded without exposing window.Youpi.pay'))
      }
    }

    const onError = () => {
      loadedScripts.delete(scriptSrc)
      reject(new Error(`Failed to load YouPI checkout script from ${scriptSrc}`))
    }

    script.addEventListener('load', onLoad, { once: true })
    script.addEventListener('error', onError, { once: true })

    if (!existingTag) {
      document.head.appendChild(script)
    }
  })

  loadedScripts.set(scriptSrc, promise)
  return promise
}

/**
 * Opens the embedded YouPI PG modal (`youpi.js`) for a server-created checkout session.
 */
export async function openYoupiCheckout(options: OpenYoupiCheckoutOptions): Promise<() => void> {
  const sdk = await loadYoupiSdk(options.portalUrl)

  const handleObserved = (event: Event) => {
    const detail = (event as CustomEvent<YoupiModalResult>).detail ?? {}
    options.onObserved?.(detail)
  }

  const cleanupListeners = () => {
    window.removeEventListener('youpi:payment:observed', handleObserved)
    window.removeEventListener('youpi:payment:success', handleObserved)
  }

  window.addEventListener('youpi:payment:observed', handleObserved)
  window.addEventListener('youpi:payment:success', handleObserved)

  const modalInstance = await Promise.resolve(
    sdk.pay({
      checkoutUrl: options.checkoutUrl,
      portalUrl: normalizeBaseUrl(options.portalUrl),
      paymentId: options.paymentId,
      order_id: options.orderId,
      orderId: options.orderId,
      amount: options.amount,
      currency: 'INR',
      name: options.name,
      description: options.description,
      handler: (result: YoupiModalResult) => {
        options.onObserved?.(result)
      },
      onFailed: (result: YoupiModalResult) => {
        cleanupListeners()
        options.onFailed?.(result)
      },
      onPaymentFailed: (result: YoupiModalResult) => {
        cleanupListeners()
        options.onFailed?.(result)
      },
      onExpired: (result: YoupiModalResult) => {
        cleanupListeners()
        options.onExpired?.(result)
      },
      onCancelled: (result: YoupiModalResult) => {
        cleanupListeners()
        options.onCancelled?.(result)
      },
      onClose: () => {
        cleanupListeners()
        options.onClose?.()
      },
    }),
  )

  return () => {
    cleanupListeners()
    modalInstance?.close?.()
  }
}
