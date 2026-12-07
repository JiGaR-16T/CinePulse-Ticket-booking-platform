export type ExportReportType = 'SHOWS_REVENUE' | 'OCCUPANCY' | 'MOVIES_REVENUE'

export interface DailyTrendDto {
  date: string
  revenue: number
  grossRevenue: number
  refundedAmount: number
  bookings: number
}

export interface TopMovieRevenueDto {
  movieId: number
  movieTitle: string
  bookingsCount: number
  grossRevenue: number
  refundedAmount: number
  netRevenue: number
}

export interface DashboardStatsDto {
  from: string
  to: string
  cityId: number | null
  grossRevenue: number
  refundedAmount: number
  netRevenue: number
  bookingsCount: number
  cancelledBookingsCount: number
  ticketsSold: number
  occupancyPercent: number
  activeShows: number
  activeMovies: number
  dailyTrend: DailyTrendDto[]
  topMovies: TopMovieRevenueDto[]
}

export interface ShowRevenueRowDto {
  showId: number
  movieId: number
  movieTitle: string
  theaterId: number
  theaterName: string
  cityName: string
  screenName: string
  formatCode: string
  languageCode: string
  startAt: string
  showStatus: string
  confirmedBookings: number
  cancelledPaidBookings: number
  ticketsSold: number
  grossCollected: number
  processedRefunds: number
  pendingRefunds: number
  failedRefundAttempts: number
  netCollected: number
  aboveAverageNetRevenue: boolean
}

export interface ShowsRevenueReportDto {
  from: string
  to: string
  cityId: number | null
  averageShowNetRevenue: number
  totalGrossCollected: number
  totalProcessedRefunds: number
  totalNetCollected: number
  totalConfirmedBookings: number
  totalTicketsSold: number
  shows: ShowRevenueRowDto[]
}

export interface ShowOccupancyRowDto {
  showId: number
  movieId: number
  movieTitle: string
  theaterId: number
  theaterName: string
  cityName: string
  screenName: string
  startAt: string
  showStatus: string
  totalSeats: number
  bookedSeats: number
  heldSeats: number
  availableSeats: number
  occupancyPercent: number
}

export interface OccupancyReportDto {
  from: string
  to: string
  cityId: number | null
  totalShows: number
  totalSeatsCapacity: number
  totalBookedSeats: number
  totalHeldSeats: number
  totalAvailableSeats: number
  overallOccupancyPercent: number
  shows: ShowOccupancyRowDto[]
}

export interface AuditLogDto {
  id: number
  actorUserId: number | null
  actorEmail: string | null
  action: string
  entityType: string
  entityId: number | null
  providerMessageId: string | null
  webhookStatus: string | null
  providerEventAt: string | null
  bizOpaqueRef: string | null
  eventDedupKey: string | null
  details: Record<string, unknown> | null
  createdAt: string
}
