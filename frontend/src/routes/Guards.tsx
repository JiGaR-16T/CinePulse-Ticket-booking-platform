import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../app/auth-context'
import { Card } from '../components/ui/Card'
import { SkeletonText } from '../components/ui/Skeleton'
import { Spinner } from '../components/ui/Spinner'
import { ForbiddenPage } from './ForbiddenPage'

function AuthLoadingFallback() {
  return (
    <div className="mx-auto max-w-lg py-12" aria-busy="true">
      <Card>
        <div className="flex items-center gap-3">
          <Spinner label="Checking session" />
          <p className="text-sm font-medium text-text-secondary">Verifying your session…</p>
        </div>
        <SkeletonText lines={3} className="mt-4" />
      </Card>
    </div>
  )
}

export function ProtectedRoute() {
  const { status } = useAuth()
  const location = useLocation()

  if (status === 'loading') {
    return <AuthLoadingFallback />
  }

  if (status === 'anonymous') {
    const next = encodeURIComponent(`${location.pathname}${location.search}`)
    return <Navigate to={`/login?next=${next}`} replace />
  }

  return <Outlet />
}

export function AdminProtectedRoute() {
  const { status, hasRole } = useAuth()
  const location = useLocation()

  if (status === 'loading') {
    return <AuthLoadingFallback />
  }

  if (status === 'anonymous') {
    const next = encodeURIComponent(`${location.pathname}${location.search}`)
    return <Navigate to={`/admin/login?next=${next}`} replace />
  }

  if (!hasRole('ADMIN')) {
    return <ForbiddenPage />
  }

  return <Outlet />
}
