import type {
  ChangePasswordRequest,
  ForgotPasswordRequest,
  ForgotPasswordResponse,
  LoginRequest,
  LogoutRequest,
  RegisterRequest,
  RegisterResponse,
  ResetPasswordRequest,
  ResetPasswordResponse,
  UpdateProfileRequest,
  UserProfileDto,
  WebLoginResponse,
} from '../types'
import { apiClient, performWebRefresh } from './client'

/** Auth and profile API module consumed by AuthProvider and Prompts #18-#19. */
export async function registerUser(payload: RegisterRequest): Promise<RegisterResponse> {
  const { data } = await apiClient.post<RegisterResponse>('/users/register', payload)
  return data
}

export async function loginWeb(payload: LoginRequest): Promise<WebLoginResponse> {
  const { data } = await apiClient.post<WebLoginResponse>('/users/login', payload, {
    _skipAuthRefresh: true,
  } as Record<string, unknown>)
  return data
}

export async function refreshWebSession(options?: {
  skipErrorToast?: boolean
}): Promise<WebLoginResponse> {
  return performWebRefresh(options)
}

export async function logoutWeb(allSessions = false): Promise<void> {
  const body: LogoutRequest = { allSessions }
  await apiClient.post<void>('/users/logout', body, {
    params: allSessions ? { allSessions: true } : undefined,
    _skipAuthRefresh: true,
  } as Record<string, unknown>)
}

export async function forgotPassword(
  payload: ForgotPasswordRequest,
): Promise<ForgotPasswordResponse> {
  const { data } = await apiClient.post<ForgotPasswordResponse>(
    '/users/forgot-password',
    payload,
  )
  return data
}

export async function resetPassword(
  payload: ResetPasswordRequest,
): Promise<ResetPasswordResponse> {
  const { data } = await apiClient.post<ResetPasswordResponse>(
    '/users/reset-password',
    payload,
  )
  return data
}

export async function getMyProfile(): Promise<UserProfileDto> {
  const { data } = await apiClient.get<UserProfileDto>('/users/me')
  return data
}

export async function updateMyProfile(
  payload: UpdateProfileRequest,
): Promise<UserProfileDto> {
  const { data } = await apiClient.put<UserProfileDto>('/users/me', payload)
  return data
}

export async function changeMyPassword(payload: ChangePasswordRequest): Promise<void> {
  await apiClient.put<void>('/users/me/password', payload)
}
