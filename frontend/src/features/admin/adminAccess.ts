import type { UserRole } from '../../types'

export type AdminAction =
  | 'dashboard:view'
  | 'users:manage'
  | 'cities:manage'
  | 'metadata:manage'
  | 'movies:manage'
  | 'theaters:manage'
  | 'screens:manage'
  | 'seats:manage'
  | 'shows:manage'
  | 'bookings:manage'
  | 'payments:view'
  | 'refunds:manage'
  | 'tickets:validate'
  | 'coupons:manage'
  | 'reviews:manage'
  | 'audit:view'
  | 'reports:export'
  | 'notifications:manage'

/**
 * UI convenience permission helper. Actual authorization is strictly enforced
 * by Spring Security ROLE_ADMIN on the backend.
 */
export function can(action: AdminAction | string, role?: UserRole | string | null): boolean {
  if (!action) return false
  if (role === undefined) {
    return true
  }
  return role === 'ADMIN'
}
