import { Capacitor } from '@capacitor/core'

export type AppPlatform = 'web' | 'android' | 'ios'

export function isNative(): boolean {
  try {
    return Capacitor.isNativePlatform()
  } catch {
    return false
  }
}

export function getPlatform(): AppPlatform {
  try {
    const raw = Capacitor.getPlatform()
    if (raw === 'android' || raw === 'ios') {
      return raw
    }
    return 'web'
  } catch {
    return 'web'
  }
}
