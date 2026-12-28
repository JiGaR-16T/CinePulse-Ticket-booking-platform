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

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const incomingUrl = new URL(request.url)

    if (!shouldProxy(incomingUrl.pathname)) {
      return env.ASSETS.fetch(request)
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
}
