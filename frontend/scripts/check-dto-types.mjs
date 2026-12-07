import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const frontendRoot = path.resolve(__dirname, '..')
const typesDir = path.join(frontendRoot, 'src', 'types')
const backendSrc = path.resolve(frontendRoot, '..', 'backend', 'src', 'main', 'java', 'com', 'cinepulse')

function collectTsTypeNames() {
  const names = new Set()
  const files = fs.readdirSync(typesDir).filter((f) => f.endsWith('.ts') && f !== 'index.ts')
  for (const file of files) {
    const content = fs.readFileSync(path.join(typesDir, file), 'utf8')
    const re = /^export\s+(?:interface|type)\s+([A-Za-z0-9_]+)/gm
    let m
    while ((m = re.exec(content)) !== null) {
      names.add(m[1])
    }
  }
  return names
}

function walkJavaFiles(dir) {
  const out = []
  if (!fs.existsSync(dir)) return out
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) {
      out.push(...walkJavaFiles(full))
    } else if (entry.name.endsWith('.java')) {
      out.push(full)
    }
  }
  return out
}

function collectBackendDtoNames() {
  const names = new Set()
  const files = walkJavaFiles(backendSrc)
  const recordRe = /\bpublic\s+record\s+([A-Za-z0-9_]+)\s*(?:<[A-Za-z0-9_,\s]+>)?\s*\(/g
  const enumRe = /\bpublic\s+enum\s+([A-Za-z0-9_]+)\s*\{/g

  for (const file of files) {
    const base = path.basename(file)
    const content = fs.readFileSync(file, 'utf8')

    if (base.includes('Dto') || base === 'PageResponse.java') {
      let m
      while ((m = recordRe.exec(content)) !== null) {
        names.add(m[1])
      }
      while ((m = enumRe.exec(content)) !== null) {
        names.add(m[1])
      }
    } else if (
      [
        'BookingStatus.java',
        'BookingTab.java',
        'CastRoleType.java',
        'DiscountType.java',
        'NotificationChannel.java',
        'NotificationEventType.java',
        'NotificationStatus.java',
        'PaymentMethod.java',
        'PaymentMode.java',
        'PaymentProviderCode.java',
        'PaymentStatus.java',
        'RefundStatus.java',
        'ShowStatus.java',
        'TicketDeliveryMode.java',
        'TicketStatus.java',
        'WhatsAppMode.java',
      ].includes(base)
    ) {
      let m
      while ((m = enumRe.exec(content)) !== null) {
        names.add(m[1])
      }
    }
  }
  return names
}

async function tryLoadOpenApiSchemas() {
  const args = process.argv.slice(2)
  const idx = args.indexOf('--openapi')
  const target = idx !== -1 && args[idx + 1] ? args[idx + 1] : process.env.OPENAPI_URL || 'http://localhost:8080/v3/api-docs'

  if (!target.startsWith('http://') && !target.startsWith('https://')) {
    const abs = path.resolve(frontendRoot, target)
    if (!fs.existsSync(abs)) return null
    const doc = JSON.parse(fs.readFileSync(abs, 'utf8'))
    return { source: abs, schemas: Object.keys(doc?.components?.schemas ?? {}) }
  }

  try {
    const res = await fetch(target, { signal: AbortSignal.timeout(5000) })
    if (!res.ok) return null
    const doc = await res.json()
    return { source: target, schemas: Object.keys(doc?.components?.schemas ?? {}) }
  } catch {
    return null
  }
}

const tsNames = collectTsTypeNames()
const openApi = await tryLoadOpenApiSchemas()

if (openApi) {
  const ignored = new Set(['ProblemDetail', 'ValidationFieldError'])
  const missing = []
  for (const rawSchema of openApi.schemas) {
    if (ignored.has(rawSchema)) continue
    if (rawSchema.startsWith('PageResponse')) {
      if (!tsNames.has('PageResponse')) missing.push('PageResponse')
      const inner = rawSchema.slice('PageResponse'.length)
      if (inner && !tsNames.has(inner)) missing.push(inner)
      continue
    }
    if (!tsNames.has(rawSchema)) {
      missing.push(rawSchema)
    }
  }
  console.log(`[gen:types-check] OpenAPI source: ${openApi.source} (${openApi.schemas.length} schemas, ${tsNames.size} TS DTO types)`)
  if (missing.length > 0) {
    console.error(`[gen:types-check] DRIFT DETECTED — missing TS types: ${missing.join(', ')}`)
    process.exit(1)
  }
  console.log('[gen:types-check] Zero OpenAPI DTO schema drift detected.')
  process.exit(0)
}

const backendDtos = collectBackendDtoNames()
const missingFromTs = [...backendDtos].filter((name) => !tsNames.has(name)).sort()

console.log(`[gen:types-check] OpenAPI endpoint unreachable; compared against backend Java DTO records (${backendDtos.size} backend DTO/enum names, ${tsNames.size} TS DTO types).`)
if (missingFromTs.length > 0) {
  console.error(`[gen:types-check] DRIFT DETECTED — missing in frontend/src/types: ${missingFromTs.join(', ')}`)
  process.exit(1)
}
console.log('[gen:types-check] Zero backend DTO/enum drift detected.')
