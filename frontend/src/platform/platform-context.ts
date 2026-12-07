import { createContext, useContext } from 'react'
import type { AppPlatform } from './platform'

export interface PlatformContextValue {
  isNative: boolean
  platform: AppPlatform
}

export const PlatformContext = createContext<PlatformContextValue>({
  isNative: false,
  platform: 'web',
})

export function usePlatform(): PlatformContextValue {
  return useContext(PlatformContext)
}
