import type { ReactNode } from 'react'
import { AuthProvider } from './AuthProvider'
import { CityProvider } from './CityProvider'
import { ToastProvider } from './ToastProvider'
import { ErrorBoundary } from '../components/common/ErrorBoundary'
import type { AuthStorage } from '../lib/storage'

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
      <ToastProvider>
        <CityProvider>
          <AuthProvider storage={authStorage} skipBootRefresh={skipBootRefresh}>
            {children}
          </AuthProvider>
        </CityProvider>
      </ToastProvider>
    </ErrorBoundary>
  )
}
