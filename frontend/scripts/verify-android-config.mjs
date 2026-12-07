import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const defaultRoot = path.resolve(__dirname, '..')

function parseRootArg(argv) {
  const rootFlagIndex = argv.indexOf('--root')
  if (rootFlagIndex !== -1 && argv[rootFlagIndex + 1]) {
    return path.resolve(argv[rootFlagIndex + 1])
  }
  return defaultRoot
}

function collectFilesRecursive(dir) {
  const results = []
  if (!fs.existsSync(dir)) return results
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) {
      results.push(...collectFilesRecursive(full))
    } else {
      results.push(full)
    }
  }
  return results
}

function fail(failures, message) {
  failures.push(message)
}

/**
 * Harmless UI/documentation strings allowed in the compiled frontend bundle even though they
 * mention words related to auth/credentials (e.g., "Forgot password", "password" form input type/label).
 */
const SECRET_PATTERN_RULES = [
  { name: 'JWT_SECRET env identifier', regex: /\bJWT_SECRET\b/ },
  { name: 'REFRESH_TOKEN_PEPPER env identifier', regex: /\bREFRESH_TOKEN_PEPPER\b/ },
  { name: 'APP_TICKET_HMAC_KEYS env identifier', regex: /\bAPP_TICKET_HMAC_KEYS\b/ },
  { name: 'WHATSAPP_ACCESS_TOKEN env identifier', regex: /\bWHATSAPP_ACCESS_TOKEN\b/ },
  { name: 'WHATSAPP_APP_SECRET env identifier', regex: /\bWHATSAPP_APP_SECRET\b/ },
  { name: 'WHATSAPP_VERIFY_TOKEN env identifier', regex: /\bWHATSAPP_VERIFY_TOKEN\b/ },
  { name: 'ROLE_MANAGER_DB_PASSWORD env identifier', regex: /\bROLE_MANAGER_DB_PASSWORD\b/ },
  { name: 'PEM private key header', regex: /-----BEGIN [A-Z ]*PRIVATE KEY-----/ },
]

// Benign XML namespace / standard URLs emitted by React/SVG/browser libraries (never API traffic).
const ALLOWED_HTTP_PREFIXES = [
  'http://www.w3.org/',
  'http://schemas.android.com/',
  'http://schemas.xmlsoap.org/',
]

// Exact SSR fallback literal (no port, no path) bundled inside react-router and axios.
const ALLOWED_EXACT_HTTP_URLS = new Set(['http://localhost'])

function scanDistForCleartextOrSecrets(distDir, failures) {
  if (!fs.existsSync(distDir)) {
    fail(failures, `Missing compiled web output directory: ${distDir}`)
    return
  }
  const files = collectFilesRecursive(distDir).filter((f) => /\.(js|mjs|html|css)$/i.test(f))
  if (files.length === 0) {
    fail(failures, `No built JS/HTML assets found under ${distDir}`)
    return
  }

  const httpMatches = []
  const secretMatches = []

  for (const filePath of files) {
    const content = fs.readFileSync(filePath, 'utf8')
    const rel = path.relative(distDir, filePath)

    const httpRegex = /http:\/\/[^\s"'`<>)]+/g
    let match
    while ((match = httpRegex.exec(content)) !== null) {
      const url = match[0]
      if (
        !ALLOWED_EXACT_HTTP_URLS.has(url) &&
        !ALLOWED_HTTP_PREFIXES.some((prefix) => url.startsWith(prefix))
      ) {
        httpMatches.push(`${rel}: ${url}`)
      }
    }

    for (const rule of SECRET_PATTERN_RULES) {
      if (rule.regex.test(content)) {
        secretMatches.push(`${rel}: matched ${rule.name}`)
      }
    }
  }

  if (httpMatches.length > 0) {
    fail(
      failures,
      `Release web bundle contains forbidden cleartext http:// URL(s): ${httpMatches.slice(0, 5).join(', ')}`,
    )
  }
  if (secretMatches.length > 0) {
    fail(
      failures,
      `Release web bundle contains forbidden server secret identifier(s): ${secretMatches.slice(0, 5).join(', ')}`,
    )
  }
}

async function loadReleaseCapacitorConfig(rootDir) {
  const prevCapEnv = process.env.CAP_ENV
  process.env.CAP_ENV = 'release'
  try {
    const tsConfigPath = path.join(rootDir, 'capacitor.config.ts')
    if (!fs.existsSync(tsConfigPath)) {
      throw new Error(`Missing ${tsConfigPath}`)
    }
    const url = `${pathToFileURL(tsConfigPath).href}?v=${Date.now()}`
    const loaded = await import(url)
    return loaded.default
  } finally {
    if (prevCapEnv === undefined) {
      delete process.env.CAP_ENV
    } else {
      process.env.CAP_ENV = prevCapEnv
    }
  }
}

async function main() {
  const rootDir = parseRootArg(process.argv.slice(2))
  const failures = []

  // 1. Evaluate capacitor.config.ts strictly under CAP_ENV=release
  try {
    const capConfig = await loadReleaseCapacitorConfig(rootDir)
    if (capConfig?.appId !== 'com.cinepulse.app') {
      fail(failures, `Expected appId "com.cinepulse.app", got "${capConfig?.appId}"`)
    }
    if (capConfig?.server?.androidScheme !== 'https') {
      fail(failures, `Expected server.androidScheme === "https", got "${capConfig?.server?.androidScheme}"`)
    }
    if (capConfig?.server?.cleartext !== false) {
      fail(failures, `Release capacitor.config.ts must set server.cleartext=false (got ${capConfig?.server?.cleartext})`)
    }
    if (capConfig?.android?.allowMixedContent !== false) {
      fail(
        failures,
        `Release capacitor.config.ts must set android.allowMixedContent=false (got ${capConfig?.android?.allowMixedContent})`,
      )
    }
  } catch (err) {
    fail(failures, `Failed evaluating capacitor.config.ts in release mode: ${err.message}`)
  }

  // 2. Check synced android/app/src/main/assets/capacitor.config.json if present
  const syncedConfigPath = path.join(rootDir, 'android/app/src/main/assets/capacitor.config.json')
  if (fs.existsSync(syncedConfigPath)) {
    try {
      const synced = JSON.parse(fs.readFileSync(syncedConfigPath, 'utf8'))
      if (synced?.appId !== 'com.cinepulse.app') {
        fail(failures, `Synced capacitor.config.json appId must be com.cinepulse.app`)
      }
      if (synced?.server?.androidScheme !== 'https') {
        fail(failures, `Synced capacitor.config.json server.androidScheme must be https`)
      }
      if (synced?.server?.cleartext === true) {
        fail(failures, `Synced capacitor.config.json must not have server.cleartext=true in release`)
      }
      if (synced?.android?.allowMixedContent === true) {
        fail(failures, `Synced capacitor.config.json must not have android.allowMixedContent=true in release`)
      }
    } catch (err) {
      fail(failures, `Invalid synced capacitor.config.json: ${err.message}`)
    }
  }

  // 3. Check main/release AndroidManifest.xml
  const mainManifestPath = path.join(rootDir, 'android/app/src/main/AndroidManifest.xml')
  if (!fs.existsSync(mainManifestPath)) {
    fail(failures, `Missing main AndroidManifest.xml at ${mainManifestPath}`)
  } else {
    const manifest = fs.readFileSync(mainManifestPath, 'utf8')
    if (!/android:usesCleartextTraffic="false"/.test(manifest)) {
      fail(failures, `Main/release AndroidManifest.xml must explicitly declare android:usesCleartextTraffic="false"`)
    }
    if (/android:networkSecurityConfig\s*=/.test(manifest)) {
      fail(failures, `Main/release AndroidManifest.xml must not reference android:networkSecurityConfig`)
    }
    if (!/android\.permission\.CAMERA/.test(manifest)) {
      fail(failures, `Main AndroidManifest.xml must declare android.permission.CAMERA`)
    }
    if (!/android\.permission\.INTERNET/.test(manifest)) {
      fail(failures, `Main AndroidManifest.xml must declare android.permission.INTERNET`)
    }
  }

  // 4. Verify debug network security XML exists ONLY under src/debug, never under src/main or src/release
  const mainXmlDir = path.join(rootDir, 'android/app/src/main/res/xml')
  const releaseDir = path.join(rootDir, 'android/app/src/release')
  if (fs.existsSync(path.join(mainXmlDir, 'network_security_config.xml'))) {
    fail(failures, `network_security_config.xml must NOT exist under src/main/res/xml`)
  }
  if (fs.existsSync(releaseDir)) {
    const releaseFiles = collectFilesRecursive(releaseDir)
    for (const rf of releaseFiles) {
      const content = fs.readFileSync(rf, 'utf8')
      if (/network_security_config|cleartextTrafficPermitted="true"|usesCleartextTraffic="true"/.test(content)) {
        fail(failures, `Release source set contains forbidden cleartext config: ${path.relative(rootDir, rf)}`)
      }
    }
  }
  const debugXmlPath = path.join(rootDir, 'android/app/src/debug/res/xml/network_security_config.xml')
  if (!fs.existsSync(debugXmlPath)) {
    fail(failures, `Missing debug-only network_security_config.xml at ${debugXmlPath}`)
  }

  // 5. Verify applicationId in android/app/build.gradle
  const buildGradlePath = path.join(rootDir, 'android/app/build.gradle')
  if (!fs.existsSync(buildGradlePath)) {
    fail(failures, `Missing build.gradle at ${buildGradlePath}`)
  } else {
    const gradle = fs.readFileSync(buildGradlePath, 'utf8')
    if (!/applicationId\s+["']com\.cinepulse\.app["']/.test(gradle)) {
      fail(failures, `android/app/build.gradle must declare applicationId "com.cinepulse.app"`)
    }
  }

  // 6. Verify release dist/ bundle contains zero cleartext API URLs and zero server secret identifiers
  scanDistForCleartextOrSecrets(path.join(rootDir, 'dist'), failures)

  if (failures.length > 0) {
    console.error('[verify-android-config] FAILED:')
    for (const item of failures) {
      console.error(`  - ${item}`)
    }
    process.exit(1)
  }

  console.log('[verify-android-config] PASS: Release Capacitor/Android config & dist/ bundle verified cleanly.')
}

await main()
