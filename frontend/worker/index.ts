export interface Env {
  ASSETS: {
    fetch(request: Request): Promise<Response>
  }
  BACKEND_ORIGIN: string
}

const PROXY_EXACT_PATHS = new Set(['/actuator/health'])

function shouldProxy(pathname: string): boolean {
  return pathname.startsWith('/api/') || PROXY_EXACT_PATHS.has(pathname)
}

function problemResponse(status: number, code: string, title: string, detail: string, instance: string): Response {
  return new Response(
    JSON.stringify({
      type: `https://cinepulse.local/problems/${status}`,
      title,
      status,
      detail,
      instance,
      code,
    }),
    {
      status,
      headers: {
        'Content-Type': 'application/problem+json; charset=utf-8',
        'Cache-Control': 'no-store',
      },
    },
  )
}

function buildUpstreamHeaders(request: Request, incomingUrl: URL): Headers {
  const headers = new Headers(request.headers)
  // Let fetch() compute the upstream Host header matching BACKEND_ORIGIN.
  headers.delete('host')
  headers.set('x-forwarded-host', incomingUrl.host)
  headers.set('x-forwarded-proto', incomingUrl.protocol.replace(/:$/, ''))

  const clientIp = request.headers.get('cf-connecting-ip')
  if (clientIp) {
    const existing = request.headers.get('x-forwarded-for')
    headers.set('x-forwarded-for', existing ? `${existing}, ${clientIp}` : clientIp)
  }

  return headers
}

function rewriteResponseHeaders(upstreamHeaders: Headers, backendOrigin: string, requestOrigin: string): Headers {
  const headers = new Headers(upstreamHeaders)
  const location = headers.get('location')
  if (location && location.startsWith(backendOrigin)) {
    headers.set('location', requestOrigin + location.slice(backendOrigin.length))
  }
  return headers
}

function withSecurityHeaders(response: Response): Response {
  const headers = new Headers(response.headers)
  headers.set('X-Content-Type-Options', 'nosniff')
  headers.set('X-Frame-Options', 'DENY')
  headers.set('Referrer-Policy', 'strict-origin-when-cross-origin')
  headers.set('Permissions-Policy', 'camera=(), microphone=(), geolocation=()')
  headers.set('Strict-Transport-Security', 'max-age=31536000; includeSubDomains')
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  })
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const incomingUrl = new URL(request.url)

    if (!shouldProxy(incomingUrl.pathname)) {
      const assetResponse = await env.ASSETS.fetch(request)
      return withSecurityHeaders(assetResponse)
    }

    const rawOrigin = (env.BACKEND_ORIGIN ?? '').trim().replace(/\/+$/, '')
    let backendUrl: URL
    try {
      backendUrl = new URL(rawOrigin)
      if (backendUrl.protocol !== 'https:' && backendUrl.protocol !== 'http:') {
        throw new Error('Invalid protocol')
      }
    } catch {
      return problemResponse(
        502,
        'BACKEND_ORIGIN_INVALID',
        'Bad Gateway',
        'BACKEND_ORIGIN is missing or not a valid HTTP(S) URL.',
        incomingUrl.pathname,
      )
    }

    const targetUrl = new URL(`${incomingUrl.pathname}${incomingUrl.search}`, backendUrl.origin)
    const method = request.method.toUpperCase()
    const hasBody = method !== 'GET' && method !== 'HEAD'

    const upstreamRequest = new Request(targetUrl.toString(), {
      method,
      headers: buildUpstreamHeaders(request, incomingUrl),
      // Forward raw body bytes untouched so webhook HMAC signatures remain valid.
      body: hasBody ? request.body : undefined,
      redirect: 'manual',
    })

    try {
      const upstreamResponse = await fetch(upstreamRequest)
      const responseHeaders = rewriteResponseHeaders(upstreamResponse.headers, backendUrl.origin, incomingUrl.origin)
      return new Response(upstreamResponse.body, {
        status: upstreamResponse.status,
        statusText: upstreamResponse.statusText,
        headers: responseHeaders,
      })
    } catch {
      return problemResponse(
        502,
        'BACKEND_UNREACHABLE',
        'Bad Gateway',
        'Unable to reach the configured CinePulse backend origin.',
        incomingUrl.pathname,
      )
    }
  },

  // Keep Render Free backend warm every 10 minutes (zero third-party uptime services needed).
  async scheduled(_controller: unknown, env: Env, ctx: { waitUntil(promise: Promise<unknown>): void }): Promise<void> {
    const rawOrigin = (env.BACKEND_ORIGIN ?? '').trim().replace(/\/+$/, '')
    if (!rawOrigin) return
    let healthUrl: string
    try {
      const parsed = new URL(rawOrigin)
      if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') return
      healthUrl = new URL('/actuator/health', parsed.origin).toString()
    } catch {
      return
    }
    ctx.waitUntil(
      fetch(healthUrl, { method: 'GET', headers: { 'User-Agent': 'CinePulse-KeepAlive/1.0' } })
        .then(() => undefined)
        .catch(() => undefined),
    )
  },
}
