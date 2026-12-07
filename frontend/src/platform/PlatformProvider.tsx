import { type ReactNode, useEffect, useMemo } from 'react'
import { getPlatform, isNative } from './platform'
import { PlatformContext } from './platform-context'
import { initNativeStatusBar } from './statusBar'

export interface PlatformProviderProps {
  children: ReactNode
}

export function PlatformProvider({ children }: PlatformProviderProps) {
  const native = isNative()
  const platform = getPlatform()

  useEffect(() => {
    if (native) {
      void initNativeStatusBar({ nativeOverride: true })
    }
  }, [native])

  const value = useMemo(
    () => ({
      isNative: native,
      platform,
    }),
    [native, platform],
  )

  return <PlatformContext.Provider value={value}>{children}</PlatformContext.Provider>
}
