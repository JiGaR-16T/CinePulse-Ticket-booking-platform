import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'

function makeValidReleaseFixture(): string {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'cinepulse-cap-verify-'))
  fs.mkdirSync(path.join(tmp, 'android/app/src/main/assets'), { recursive: true })
  fs.mkdirSync(path.join(tmp, 'android/app/src/debug/res/xml'), { recursive: true })
  fs.mkdirSync(path.join(tmp, 'dist/assets'), { recursive: true })

  fs.writeFileSync(
    path.join(tmp, 'capacitor.config.ts'),
    `const isDebug = process.env.CAP_ENV === 'debug';
export default {
  appId: 'com.cinepulse.app',
  appName: 'CinePulse',
  webDir: 'dist',
  server: { androidScheme: 'https', cleartext: isDebug },
  android: { allowMixedContent: isDebug },
};`,
  )
  fs.writeFileSync(
    path.join(tmp, 'android/app/src/main/assets/capacitor.config.json'),
    JSON.stringify({
      appId: 'com.cinepulse.app',
      server: { androidScheme: 'https', cleartext: false },
      android: { allowMixedContent: false },
    }),
  )
  fs.writeFileSync(
    path.join(tmp, 'android/app/src/main/AndroidManifest.xml'),
    `<manifest xmlns:android="http://schemas.android.com/apk/res/android">
  <application android:usesCleartextTraffic="false"></application>
  <uses-permission android:name="android.permission.INTERNET" />
  <uses-permission android:name="android.permission.CAMERA" />
</manifest>`,
  )
  fs.writeFileSync(
    path.join(tmp, 'android/app/src/debug/res/xml/network_security_config.xml'),
    `<network-security-config><domain-config cleartextTrafficPermitted="true"><domain>10.0.2.2</domain></domain-config></network-security-config>`,
  )
  fs.writeFileSync(
    path.join(tmp, 'android/app/build.gradle'),
    `android { defaultConfig { applicationId "com.cinepulse.app" } }`,
  )
  fs.writeFileSync(
    path.join(tmp, 'dist/assets/index.js'),
    `const API = "https://api.cinepulse.example/api/v1"; const UI_LABEL = "Forgot password";`,
  )
  return tmp
}

describe('verify-android-config.mjs release guard script', () => {
  it('passes on valid release fixture and fails on cleartext, leaked http:// URLs, leaked secrets, main network XML, and manifest/appId mutations', () => {
    const frontendRoot = path.resolve(process.cwd())
    const verifyScript = path.join(frontendRoot, 'scripts', 'verify-android-config.mjs')

    const validDir = makeValidReleaseFixture()
    try {
      const ok = spawnSync(process.execPath, [verifyScript, '--root', validDir], {
        encoding: 'utf8',
      })
      expect(ok.status).toBe(0)
      expect(ok.stdout).toContain('PASS')

      // Mutation 1: cleartext=true in capacitor.config.ts
      const badCleartext = makeValidReleaseFixture()
      fs.writeFileSync(
        path.join(badCleartext, 'capacitor.config.ts'),
        `export default { appId: 'com.cinepulse.app', server: { androidScheme: 'https', cleartext: true }, android: { allowMixedContent: false } };`,
      )
      const res1 = spawnSync(process.execPath, [verifyScript, '--root', badCleartext], {
        encoding: 'utf8',
      })
      expect(res1.status).toBe(1)
      expect(res1.stderr).toContain('server.cleartext=false')

      // Mutation 2: http:// API URL leaked in release dist bundle
      const badHttpBundle = makeValidReleaseFixture()
      fs.writeFileSync(
        path.join(badHttpBundle, 'dist/assets/index.js'),
        `const API = "http://10.0.2.2:8080/api/v1";`,
      )
      const res2 = spawnSync(process.execPath, [verifyScript, '--root', badHttpBundle], {
        encoding: 'utf8',
      })
      expect(res2.status).toBe(1)
      expect(res2.stderr).toContain('cleartext http:// URL')

      // Mutation 3: secret identifier leaked in bundle
      const badSecretBundle = makeValidReleaseFixture()
      fs.writeFileSync(
        path.join(badSecretBundle, 'dist/assets/index.js'),
        `const KEY = "JWT_SECRET";`,
      )
      const res3 = spawnSync(process.execPath, [verifyScript, '--root', badSecretBundle], {
        encoding: 'utf8',
      })
      expect(res3.status).toBe(1)
      expect(res3.stderr).toContain('JWT_SECRET')

      // Mutation 4: debug network_security_config placed under src/main/res/xml
      const badMainXml = makeValidReleaseFixture()
      fs.mkdirSync(path.join(badMainXml, 'android/app/src/main/res/xml'), { recursive: true })
      fs.writeFileSync(
        path.join(badMainXml, 'android/app/src/main/res/xml/network_security_config.xml'),
        '<network-security-config />',
      )
      const res4 = spawnSync(process.execPath, [verifyScript, '--root', badMainXml], {
        encoding: 'utf8',
      })
      expect(res4.status).toBe(1)
      expect(res4.stderr).toContain('src/main/res/xml')

      // Mutation 5: missing CAMERA or usesCleartextTraffic="true"
      const badManifest = makeValidReleaseFixture()
      fs.writeFileSync(
        path.join(badManifest, 'android/app/src/main/AndroidManifest.xml'),
        `<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:usesCleartextTraffic="true"></application></manifest>`,
      )
      const res5 = spawnSync(process.execPath, [verifyScript, '--root', badManifest], {
        encoding: 'utf8',
      })
      expect(res5.status).toBe(1)
      expect(res5.stderr).toContain('usesCleartextTraffic="false"')
      expect(res5.stderr).toContain('CAMERA')
    } finally {
      for (const tmpDir of fs.readdirSync(os.tmpdir())) {
        if (tmpDir.startsWith('cinepulse-cap-verify-')) {
          fs.rmSync(path.join(os.tmpdir(), tmpDir), { recursive: true, force: true })
        }
      }
    }
  })
})
