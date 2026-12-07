import type { Style } from '@capacitor/status-bar'
import { isNative } from './platform'

const DEFAULT_HEADER_SLATE_HEX = '#333545'

export interface StatusBarPluginLike {
  setStyle: (options: { style: Style }) => Promise<void>
  setOverlaysWebView: (options: { overlay: boolean }) => Promise<void>
  setBackgroundColor: (options: { color: string }) => Promise<void>
}

export interface InitStatusBarOptions {
  nativeOverride?: boolean
  statusBarPlugin?: StatusBarPluginLike
}

function resolveSlateHeaderColor(): string {
  if (typeof window !== 'undefined' && typeof getComputedStyle === 'function') {
    const tokenVal = getComputedStyle(document.documentElement)
      .getPropertyValue('--color-slate-header')
      .trim()
    if (/^#[0-9a-fA-F]{6}$/.test(tokenVal)) {
      return tokenVal
    }
  }
  return DEFAULT_HEADER_SLATE_HEX
}

/**
 * Initializes native Android StatusBar styling cleanly to match CinePulse's dark slate header
 * (#333545) with light status bar icons (`Style.Dark`) and overlay/safe-area compatibility.
 * Gracefully ignores Android 15+ no-ops on setOverlaysWebView/setBackgroundColor.
 */
export async function initNativeStatusBar(options: InitStatusBarOptions = {}): Promise<void> {
  const native = options.nativeOverride ?? isNative()
  if (!native) return

  try {
    const plugin: StatusBarPluginLike =
      options.statusBarPlugin ?? (await import('@capacitor/status-bar')).StatusBar
    const styleValue = 'DARK' as Style

    await plugin.setStyle({ style: styleValue })
    await plugin.setOverlaysWebView({ overlay: true }).catch(() => undefined)
    await plugin
      .setBackgroundColor({ color: resolveSlateHeaderColor() })
      .catch(() => undefined)
  } catch {
    // WebView or test fallback without native StatusBar plugin
  }
}
