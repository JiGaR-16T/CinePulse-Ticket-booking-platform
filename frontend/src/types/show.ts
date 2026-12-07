export type ShowStatus = 'SCHEDULED' | 'CANCELLED' | 'COMPLETED'

export type ShowAvailabilityColor = 'GREEN' | 'AMBER' | 'SOLD_OUT'

export type EffectiveSeatStatus = 'AVAILABLE' | 'HOLD' | 'HELD_BY_ME' | 'BOOKED'

export interface CreateShowRequest {
  movieId: number
  screenId: number
  languageId: number
  formatId: number
  startAt: string
  bufferMinutes?: number
  basePrice: number
}

export interface ShowMovieRef {
  id: number
  title: string
}

export interface ShowScreenRef {
  id: number
  name: string
}

export interface ShowTheaterRef {
  id: number
  name: string
  timezone: string
}

export interface ShowLanguageRef {
  id: number
  code: string
  name: string
}

export interface ShowFormatRef {
  id: number
  code: string
  name: string
}

export interface TierPriceSummaryDto {
  category: string
  minimumPrice: number
  maximumPrice: number
}

export interface AdminShowDto {
  id: number
  movie: ShowMovieRef
  screen: ShowScreenRef
  theater: ShowTheaterRef
  language: ShowLanguageRef
  format: ShowFormatRef
  startAtUtc: string
  startAtLocal: string
  localDate: string
  endAt: string
  cleaningEndAt: string
  bufferMinutes: number
  basePrice: number
  status: ShowStatus
  totalSeats: number
  availableSeats: number
  heldSeats: number
  bookedSeats: number
  tierPrices: TierPriceSummaryDto[]
}

export interface PublicShowSummaryDto {
  showId: number
  screenId: number
  screenName: string
  startAtUtc: string
  startAtLocal: string
  localDate: string
  formatCode: string
  languageName: string
  allowsCancellation: boolean
  availableSeats: number
  totalSeats: number
  statusColor: ShowAvailabilityColor
  tierPriceSummary: TierPriceSummaryDto[]
}

export interface TheatreWithShowsDto {
  id: number
  name: string
  area: string | null
  address: string
  timezone: string
  allowsCancellation: boolean
  shows: PublicShowSummaryDto[]
}

export interface MovieWithShowsDto {
  id: number
  title: string
  certification: string | null
  durationMinutes: number
  posterUrl: string | null
  rating: number | null
  shows: PublicShowSummaryDto[]
}

export interface SeatTierDto {
  categoryId: number
  name: string
  minimumPrice: number
  maximumPrice: number
  price: number
}

export interface SeatLayoutItemDto {
  seatId: number
  row: string
  number: string
  column: number
  label: string
  categoryId: number
  categoryName: string
  effectiveStatus: EffectiveSeatStatus
  price: number
  screenId: number
}

export interface SeatLayoutDto {
  showId: number
  movieId: number
  movieTitle: string
  theaterId: number
  theaterName: string
  screenId: number
  screenName: string
  timezone: string
  formatCode: string
  languageName: string
  allowsCancellation: boolean
  startAtUtc: string
  startAtLocal: string
  localDate: string
  availableSeats: number
  totalSeats: number
  statusColor: ShowAvailabilityColor
  rows: string[]
  maxColumns: number
  tiers: SeatTierDto[]
  seats: SeatLayoutItemDto[]
}

export interface ShowCancelFailureDto {
  bookingId: number
  code: string
  message: string
}

export interface ShowCancelResponse {
  showId: number
  showStatus: ShowStatus
  cancelledBookings: number
  refundedBookings: number
  zeroAmountBookings: number
  skippedUsedTickets: number
  failures: ShowCancelFailureDto[]
}
