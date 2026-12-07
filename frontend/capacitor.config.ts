import type { CapacitorConfig } from '@capacitor/cli'

const isDebugBuild = process.env.CAP_ENV === 'debug'

const config: CapacitorConfig = {
  appId: 'com.cinepulse.app',
  appName: 'CinePulse',
  webDir: 'dist',
  server: {
    androidScheme: 'https',
    cleartext: isDebugBuild,
  },
  android: {
    allowMixedContent: isDebugBuild,
  },
}

export default config
