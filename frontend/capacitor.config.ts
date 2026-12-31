import type { CapacitorConfig } from '@capacitor/cli'

const isDebugBuild = process.env.CAP_ENV === 'debug'

const config: CapacitorConfig = {
  appId: 'com.cinepulse.app',
  appName: 'CinePulse',
  webDir: 'dist',
  backgroundColor: '#0A0F1E',
  server: {
    androidScheme: 'https',
    cleartext: isDebugBuild,
  },
  android: {
    allowMixedContent: isDebugBuild,
  },
}

export default config
