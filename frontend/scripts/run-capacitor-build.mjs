import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const frontendDir = path.resolve(__dirname, '..')
const androidDir = path.join(frontendDir, 'android')
const isWindows = process.platform === 'win32'

function run(command, args, { cwd = frontendDir, env = process.env } = {}) {
  const isWindowsBatch = isWindows && /\.(cmd|bat)$/i.test(command)
  const result = isWindowsBatch
    ? spawnSync('cmd.exe', ['/d', '/s', '/c', command, ...args], {
        cwd,
        env,
        stdio: 'inherit',
      })
    : spawnSync(command, args, {
        cwd,
        env,
        stdio: 'inherit',
      })
  if (result.error) {
    throw result.error
  }
  if (typeof result.status === 'number' && result.status !== 0) {
    process.exit(result.status)
  }
}

function hasFullAndroidSdk() {
  const candidates = [
    process.env.ANDROID_HOME,
    process.env.ANDROID_SDK_ROOT,
    isWindows && process.env.LOCALAPPDATA
      ? path.join(process.env.LOCALAPPDATA, 'Android', 'Sdk')
      : null,
  ].filter(Boolean)

  for (const sdkRoot of candidates) {
    if (
      fs.existsSync(path.join(sdkRoot, 'platforms')) &&
      fs.existsSync(path.join(sdkRoot, 'build-tools'))
    ) {
      return sdkRoot
    }
  }
  return null
}

const mode = process.argv[2]
const npmCmd = isWindows ? 'npm.cmd' : 'npm'
const npxCmd = isWindows ? 'npx.cmd' : 'npx'
const gradleCmd = isWindows ? path.join(androidDir, 'gradlew.bat') : path.join(androidDir, 'gradlew')

if (mode === 'web-debug') {
  const env = {
    ...process.env,
    CAP_ENV: 'debug',
    VITE_API_BASE_URL: process.env.VITE_API_BASE_URL || 'http://10.0.2.2:8080/api/v1',
  }
  run(npmCmd, ['run', 'build'], { env })
} else if (mode === 'sync-debug') {
  const env = {
    ...process.env,
    CAP_ENV: 'debug',
  }
  run(npxCmd, ['cap', 'sync', 'android'], { env })
} else if (mode === 'android-debug') {
  const env = {
    ...process.env,
    CAP_ENV: 'debug',
    VITE_API_BASE_URL: process.env.VITE_API_BASE_URL || 'http://10.0.2.2:8080/api/v1',
  }
  run(npmCmd, ['run', 'build'], { env })
  run(npxCmd, ['cap', 'sync', 'android'], { env })

  const sdk = hasFullAndroidSdk()
  if (!sdk) {
    console.error(
      '[android-debug] Full Android SDK (platforms & build-tools for API 36) is not installed on this host.',
    )
    console.error('Install Android Studio / SDK API 36 and run: cd frontend\\android && .\\gradlew.bat assembleDebug')
    process.exit(1)
  }
  run(gradleCmd, ['assembleDebug'], { cwd: androidDir, env })
} else if (mode === 'release-check') {
  const env = {
    ...process.env,
    CAP_ENV: 'release',
    VITE_API_BASE_URL: process.env.VITE_API_BASE_URL || 'https://api.cinepulse.example/api/v1',
  }
  run(npmCmd, ['run', 'build'], { env })
  run(npxCmd, ['cap', 'sync', 'android'], { env })

  const sdk = hasFullAndroidSdk()
  if (sdk) {
    run(gradleCmd, ['assembleRelease'], { cwd: androidDir, env })
  } else {
    console.warn(
      '[android:release:check] Full Android SDK (platforms/build-tools) absent — skipping Gradle assembleRelease; running static release verification.',
    )
  }
  run(process.execPath, [path.join(frontendDir, 'scripts', 'verify-android-config.mjs')], { env })
} else {
  console.error('Usage: node scripts/run-capacitor-build.mjs <web-debug|sync-debug|android-debug|release-check>')
  process.exit(2)
}
