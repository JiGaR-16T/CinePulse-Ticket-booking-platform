import { createContext, useContext } from 'react'
import type {
  LoginRequest,
  RegisterRequest,
  RegisterResponse,
  UserRole,
  UserSummaryDto,
  WebLoginResponse,
} from '../types'

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous'

export interface AuthState {
  status: AuthStatus
  user: UserSummaryDto | null
  accessToken: string | null
  csrfToken: string | null
}

export interface LogoutOptions {
  redirectTo?: string | null
}

export interface AuthContextValue extends AuthState {
  login: (payload: LoginRequest) => Promise<WebLoginResponse>
  register: (payload: RegisterRequest) => Promise<RegisterResponse>
  logout: (allSessions?: boolean, options?: LogoutOptions) => Promise<void>
  hasRole: (role: UserRole) => boolean
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider')
  }
  return ctx
}
