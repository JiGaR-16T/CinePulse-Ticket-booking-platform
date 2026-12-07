import { defineConfig } from 'vitest/config'
import { loadEnv, type Plugin } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

function capacitorReleaseHttpsGuard(): Plugin {
  return {
    name: 'cinepulse-capacitor-release-https-guard',
    configResolved(config) {
      const capEnv = process.env.CAP_ENV
      // Normal web builds omit CAP_ENV and use same-origin /api/v1.
      // Any Capacitor release build (CAP_ENV set and not 'debug'/'web') MUST specify an https:// VITE_API_BASE_URL.
      if (config.command === 'build' && capEnv && capEnv !== 'debug' && capEnv !== 'web') {
        const env = loadEnv(config.mode, config.root, 'VITE_')
        const apiBaseUrl = (process.env.VITE_API_BASE_URL ?? env.VITE_API_BASE_URL ?? '').trim()
        if (!apiBaseUrl || !apiBaseUrl.startsWith('https://')) {
          throw new Error(
            `[Capacitor Release Guard] CAP_ENV="${capEnv}" requires VITE_API_BASE_URL to start with "https://", got "${apiBaseUrl || '<missing>'}".`,
          )
        }
      }
    },
  }
}

export default defineConfig({
  plugins: [react(), tailwindcss(), capacitorReleaseHttpsGuard()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: false,
      },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: './src/test/setup.ts',
    css: false,
    exclude: ['**/node_modules/**', '**/dist/**', 'e2e/**'],
    testTimeout: 15000,
    maxWorkers: 4,
  },
})
