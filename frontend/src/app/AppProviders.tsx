import type { ReactNode } from 'react'
import { AuthProvider } from './AuthProvider'
import { CityProvider } from './CityProvider'
import { ThemeAuthSync } from './ThemeAuthSync'
import { ThemeProvider } from './ThemeProvider'
import { ToastProvider } from './ToastProvider'
import { ErrorBoundary } from '../components/common/ErrorBoundary'
import type { AuthStorage } from '../lib/storage'
import { CapacitorBackHandler, PlatformProvider } from '../platform'

export interface AppProvidersProps {
  children: ReactNode
  authStorage?: AuthStorage
  skipBootRefresh?: boolean
}

export function AppProviders({
  children,
  authStorage,
  skipBootRefresh = false,
}: AppProvidersProps) {
  return (
    <ErrorBoundary>
      <PlatformProvider>
        <ThemeProvider>
          <ToastProvider>
            <CityProvider>
              <AuthProvider storage={authStorage} skipBootRefresh={skipBootRefresh}>
                <ThemeAuthSync />
                <CapacitorBackHandler />
                {children}
              </AuthProvider>
            </CityProvider>
          </ToastProvider>
        </ThemeProvider>
      </PlatformProvider>
    </ErrorBoundary>
  )
}
