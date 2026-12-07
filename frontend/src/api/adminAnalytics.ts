import type {
  AuditLogDto,
  DashboardStatsDto,
  ExportReportType,
  OccupancyReportDto,
  PageResponse,
  ShowsRevenueReportDto,
} from '../types'
import { apiClient, compactParams } from './client'

/** Admin dashboard, audit log & analytical reports API module consumed in Prompt #21. */
export async function getAdminDashboardStats(
  params: { from?: string; to?: string; cityId?: number } = {},
  signal?: AbortSignal,
): Promise<DashboardStatsDto> {
  const { data } = await apiClient.get<DashboardStatsDto>('/admin/dashboard/stats', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function listAdminAuditLogs(
  params: {
    actorUserId?: number
    action?: string
    entityType?: string
    from?: string
    to?: string
    page?: number
    size?: number
  } = {},
  signal?: AbortSignal,
): Promise<PageResponse<AuditLogDto>> {
  const { data } = await apiClient.get<PageResponse<AuditLogDto>>('/admin/audit-logs', {
    params: compactParams(params),
    signal,
  })
  return data
}

export async function getShowsRevenueReport(
  params: { from?: string; to?: string; cityId?: number } = {},
  signal?: AbortSignal,
): Promise<ShowsRevenueReportDto> {
  const { data } = await apiClient.get<ShowsRevenueReportDto>(
    '/admin/reports/shows-revenue',
    {
      params: compactParams(params),
      signal,
    },
  )
  return data
}

export async function getOccupancyReport(
  params: { from?: string; to?: string; cityId?: number } = {},
  signal?: AbortSignal,
): Promise<OccupancyReportDto> {
  const { data } = await apiClient.get<OccupancyReportDto>('/admin/reports/occupancy', {
    params: compactParams(params),
    signal,
  })
  return data
}

export interface CsvDownloadResult {
  blob: Blob
  filename: string
}

export function extractCsvFilename(
  contentDisposition: unknown,
  fallback = 'cinepulse-report.csv',
): string {
  if (typeof contentDisposition !== 'string' || !contentDisposition) {
    return fallback
  }
  const utfMatch = /filename\*=UTF-8''([^;\s]+)/i.exec(contentDisposition)
  if (utfMatch?.[1]) {
    try {
      return decodeURIComponent(utfMatch[1].trim())
    } catch {
      return utfMatch[1].trim()
    }
  }
  const quotedMatch = /filename="([^"]+)"/i.exec(contentDisposition)
  if (quotedMatch?.[1]) {
    return quotedMatch[1].trim()
  }
  const plainMatch = /filename=([^;\s]+)/i.exec(contentDisposition)
  if (plainMatch?.[1]) {
    return plainMatch[1].trim()
  }
  return fallback
}

export async function exportAdminReportCsv(
  params: {
    from?: string
    to?: string
    cityId?: number
    reportType?: ExportReportType
  } = {},
  signal?: AbortSignal,
): Promise<Blob> {
  const { data } = await apiClient.get<Blob>('/admin/reports/export', {
    params: compactParams(params),
    responseType: 'blob',
    signal,
  })
  return data
}

export async function downloadAdminReportCsv(
  params: {
    from?: string
    to?: string
    cityId?: number
    reportType?: ExportReportType
  } = {},
  signal?: AbortSignal,
): Promise<CsvDownloadResult> {
  const response = await apiClient.get<Blob>('/admin/reports/export', {
    params: compactParams(params),
    responseType: 'blob',
    signal,
  })
  const fallbackName = `cinepulse-${(params.reportType ?? 'SHOWS_REVENUE').toLowerCase().replaceAll('_', '-')}.csv`
  const filename = extractCsvFilename(response.headers?.['content-disposition'], fallbackName)
  return { blob: response.data, filename }
}
