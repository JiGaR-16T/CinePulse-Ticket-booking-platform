import axios from 'axios'
import type { ApiError, ValidationFieldError } from '../types'

interface ProblemDetailShape {
  status?: unknown
  code?: unknown
  title?: unknown
  detail?: unknown
  errors?: unknown
  requestId?: unknown
}

function parseValidationErrors(raw: unknown): ValidationFieldError[] {
  if (!Array.isArray(raw)) return []
  const result: ValidationFieldError[] = []
  for (const item of raw) {
    if (
      item &&
      typeof item === 'object' &&
      'field' in item &&
      'message' in item &&
      typeof (item as { field: unknown }).field === 'string' &&
      typeof (item as { message: unknown }).message === 'string'
    ) {
      result.push({
        field: (item as { field: string }).field,
        message: (item as { message: string }).message,
      })
    }
  }
  return result
}

export function normalizeApiError(error: unknown): ApiError {
  if (isApiError(error)) {
    return error
  }

  if (axios.isAxiosError(error)) {
    if (!error.response) {
      return {
        status: 0,
        code: error.code === 'ECONNABORTED' ? 'REQUEST_TIMEOUT' : 'NETWORK_ERROR',
        title: 'Network Error',
        detail:
          error.code === 'ECONNABORTED'
            ? 'The request timed out. Please check your connection and try again.'
            : 'Unable to reach CinePulse server. Please check your internet connection and retry.',
        errors: [],
        isNetworkError: true,
      }
    }

    const status = error.response.status
    const data = error.response.data as ProblemDetailShape | string | null | undefined

    if (data && typeof data === 'object') {
      const code =
        typeof data.code === 'string' && data.code.trim() ? data.code : `HTTP_${status}`
      const title =
        typeof data.title === 'string' && data.title.trim()
          ? data.title
          : error.response.statusText || 'Request failed'
      const detail =
        typeof data.detail === 'string' && data.detail.trim()
          ? data.detail
          : title
      const requestId =
        typeof data.requestId === 'string' && data.requestId.trim()
          ? data.requestId
          : error.response.headers?.['x-request-id']
      const rawRetryAfter = error.response.headers?.['retry-after']
      const parsedRetryAfter =
        rawRetryAfter !== undefined && rawRetryAfter !== null
          ? Number.parseInt(String(rawRetryAfter), 10)
          : Number.NaN
      return {
        status: typeof data.status === 'number' ? data.status : status,
        code,
        title,
        detail,
        errors: parseValidationErrors(data.errors),
        requestId: typeof requestId === 'string' ? requestId : undefined,
        isNetworkError: false,
        ...(Number.isFinite(parsedRetryAfter) && parsedRetryAfter >= 0
          ? { retryAfterSeconds: parsedRetryAfter }
          : {}),
      }
    }

    return {
      status,
      code: `HTTP_${status}`,
      title: error.response.statusText || 'Request failed',
      detail:
        typeof data === 'string' && data.trim()
          ? data
          : 'An unexpected error occurred while processing your request.',
      errors: [],
      isNetworkError: false,
    }
  }

  if (error instanceof Error) {
    return {
      status: 0,
      code: 'CLIENT_ERROR',
      title: 'Unexpected Error',
      detail: error.message || 'An unexpected error occurred.',
      errors: [],
      isNetworkError: false,
    }
  }

  return {
    status: 0,
    code: 'UNKNOWN_ERROR',
    title: 'Unexpected Error',
    detail: 'An unexpected error occurred.',
    errors: [],
    isNetworkError: false,
  }
}

export function isApiError(value: unknown): value is ApiError {
  return Boolean(
    value &&
      typeof value === 'object' &&
      'status' in value &&
      'code' in value &&
      'title' in value &&
      'detail' in value &&
      'errors' in value &&
      Array.isArray((value as ApiError).errors),
  )
}

export function fieldErrors(error: ApiError | null | undefined): Record<string, string> {
  if (!error || !error.errors.length) return {}
  const map: Record<string, string> = {}
  for (const item of error.errors) {
    if (!map[item.field]) {
      map[item.field] = item.message
    }
  }
  return map
}
