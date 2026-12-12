export { isNative, getPlatform, type AppPlatform } from './platform'
export { PlatformContext, usePlatform, type PlatformContextValue } from './platform-context'
export { PlatformProvider, type PlatformProviderProps } from './PlatformProvider'
export {
  CapacitorAuthStorage,
  getSharedCapacitorAuthStorage,
  type CapacitorAuthStorageOptions,
  type SecureStorageLike,
} from './CapacitorAuthStorage'
export {
  loginMobile,
  refreshMobileSession,
  logoutMobile,
  toWebLoginShape,
} from './MobileAuthClient'
export {
  CapacitorBackHandler,
  type CapacitorAppPluginLike,
  type CapacitorBackHandlerProps,
} from './CapacitorBackHandler'
export {
  initNativeStatusBar,
  type InitStatusBarOptions,
  type StatusBarPluginLike,
} from './statusBar'
export {
  prepareScannerCameraAccess,
  type ScannerCameraCheckResult,
} from './cameraPermission'
export {
  detectCurrentCoordinates,
  type CapacitorGeolocationLike,
  type Coordinates,
  type DetectLocationOptions,
  type GeolocationFailureReason,
  type GeolocationResult,
} from './geolocation'
