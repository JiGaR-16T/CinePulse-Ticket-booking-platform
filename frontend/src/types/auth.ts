import type { TicketDeliveryMode } from './common'

export interface RegisterRequest {
  name: string
  email: string
  phone?: string | null
  password: string
  whatsappNumber: string
  whatsappOptIn: boolean
}

export interface RegisterResponse {
  userId: number
  name: string
  email: string
  role: string
  ticketMode: TicketDeliveryMode
}

export interface LoginRequest {
  email: string
  password: string
}

export interface UserSummaryDto {
  userId: number
  name: string
  email: string
  role: string
  ticketMode: TicketDeliveryMode
}

export interface WebLoginResponse {
  accessToken: string
  tokenType: string
  expiresInSec: number
  user: UserSummaryDto
  csrfToken: string
}

export interface MobileAuthResponse {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresInSec: number
  user: UserSummaryDto
}

export interface UserPreferencesDto {
  themeId: string
  preferredGenres: string[]
  preferredLanguages: string[]
}

export interface UpdatePreferencesRequest {
  themeId?: string
  preferredGenres?: string[]
  preferredLanguages?: string[]
}

export interface WatchlistItemDto {
  movieId: number
  title: string
  posterUrl: string | null
  releaseDate: string
  certification: string | null
}

export interface MobileRefreshRequest {
  refreshToken: string
}

export interface LogoutRequest {
  allSessions?: boolean
}

export interface ForgotPasswordRequest {
  email: string
}

export interface ForgotPasswordResponse {
  message: string
  devResetToken?: string | null
}

export interface ResetPasswordRequest {
  token: string
  newPassword: string
}

export interface ResetPasswordResponse {
  message: string
}

export interface UserProfileDto {
  userId: number
  name: string
  email: string
  phone: string | null
  whatsappNumber: string | null
  whatsappOptIn: boolean
  whatsappOptedInAt: string | null
  role: string
  ticketMode: TicketDeliveryMode
  fbPreference: boolean
  createdAt: string
}

export interface UpdateProfileRequest {
  name: string
  phone?: string | null
  whatsappNumber?: string | null
  whatsappOptIn: boolean
  ticketMode: TicketDeliveryMode
  fbPreference: boolean
}

export interface ChangePasswordRequest {
  currentPassword: string
  newPassword: string
}

export interface AdminUserSummaryDto {
  userId: number
  name: string
  email: string
  phone: string | null
  role: string
  isActive: boolean
  authzVersion: number
  ticketMode: TicketDeliveryMode
  whatsappOptIn: boolean
  createdAt: string
  updatedAt: string
}

export interface UpdateUserStatusRequest {
  isActive: boolean
}

export interface UserStatusResponse {
  userId: number
  email: string
  role: string
  isActive: boolean
  authzVersion: number
  updatedAt: string
}

export interface ChangeUserRoleRequest {
  roleName: string
  reason?: string | null
}

export interface UserRoleChangeResponse {
  userId: number
  email: string
  previousRole: string
  role: string
  authzVersion: number
  updatedAt: string
}
