export type CastRoleType = 'ACTOR' | 'DIRECTOR' | 'CREW'

export type DerivedMovieStatus = 'NOW_SHOWING' | 'COMING_SOON' | 'NO_UPCOMING_SHOWS'

export type MovieStatusFilter = 'NOW_SHOWING' | 'COMING_SOON' | 'ALL'

export type MovieSortOption = 'POPULARITY' | 'RATING_DESC' | 'RELEASE_DESC'

export interface CityDto {
  id: number
  name: string
  state: string
  isPopular: boolean
}

export interface GenreDto {
  id: number
  name: string
}

export interface LanguageDto {
  id: number
  code: string
  name: string
}

export interface FormatDto {
  id: number
  code: string
  name: string
}

export interface MovieCardDto {
  id: number
  title: string
  posterUrl: string | null
  certification: string | null
  durationMinutes: number
  rating: number | null
  votesCount: number
  releaseDate: string
  derivedStatus: DerivedMovieStatus
  languages: string[]
  formats: string[]
  genres: string[]
  backdropUrl?: string | null
  tmdbId?: number | null
  metadataSource?: string | null
  trailerWatchUrl?: string | null
  trailerSearchUrl?: string | null
  description?: string | null
}

export interface MovieCastDto {
  id: number
  personName: string
  roleType: CastRoleType
  characterName: string | null
  displayOrder: number
  photoUrl?: string | null
}

export interface MovieDetailDto {
  id: number
  title: string
  description: string | null
  posterUrl: string | null
  trailerUrl: string | null
  certification: string | null
  durationMinutes: number
  rating: number | null
  votesCount: number
  releaseDate: string
  derivedStatus: DerivedMovieStatus
  languages: string[]
  formats: string[]
  genres: string[]
  cast: MovieCastDto[]
  backdropUrl?: string | null
  tmdbId?: number | null
  metadataSource?: string | null
  trailerWatchUrl?: string | null
  trailerSearchUrl?: string | null
}

export interface TmdbStatusDto {
  configured: boolean
  imageBaseUrl: string
  mode: 'LIVE' | 'FALLBACK_DEMO'
}

export interface TmdbMovieSummaryDto {
  tmdbId: number
  title: string
  overview: string
  posterPath: string | null
  posterUrl: string | null
  backdropPath: string | null
  backdropUrl: string | null
  releaseDate: string
  voteAverage: number
  voteCount: number
  originalLanguage: string
  genreIds: number[]
}

export interface TmdbCastDto {
  id: number
  name: string
  character: string
  profileUrl: string | null
  order: number
  roleType?: string
}

export interface TmdbMovieDetailDto {
  tmdbId: number
  title: string
  tagline: string
  overview: string
  posterUrl: string | null
  backdropUrl: string | null
  trailerUrl: string | null
  releaseDate: string
  runtimeMinutes: number | null
  voteAverage: number
  voteCount: number
  originalLanguage: string
  certification?: string
  genres: string[]
  spokenLanguages?: string[]
  cast: TmdbCastDto[]
}

export interface TmdbImportResponse {
  configured: boolean
  fetched: number
  created: number
  updated: number
  skipped: number
  message: string
}

export interface TmdbSyncRequest {
  tmdbId?: number
  targetMovieId?: number
  category?: 'now_playing' | 'upcoming' | 'popular' | 'top_rated' | 'trending'
  limit?: number
}

export interface TmdbSyncResponse {
  configured: boolean
  processed: number
  enriched: number
  created: number
  message: string
  affectedMovieIds: number[]
}

export interface TheaterSummaryDto {
  id: number
  name: string
  area: string | null
  address: string
  timezone: string
  allowsCancellation: boolean
  screenCount: number
  soundTypes: string[]
  supportedFormats: string[]
  facilities?: string[]
  showsTodayCount?: number
}

export interface BookingWindowDto {
  days: number
  firstDate: string
  lastDate: string
}

export interface CityRequest {
  name: string
  state: string
  isPopular?: boolean
}

export interface GenreRequest {
  name: string
}

export interface LanguageRequest {
  code: string
  name: string
}

export interface FormatRequest {
  code: string
  name: string
}

export interface MovieCastRequest {
  personName: string
  roleType: CastRoleType
  characterName?: string | null
  displayOrder?: number
}

export interface AdminMovieRequest {
  title: string
  description?: string | null
  genreIds: number[]
  languageIds: number[]
  formatIds: number[]
  cast?: MovieCastRequest[]
  durationMinutes: number
  certification?: string | null
  releaseDate: string
  posterUrl?: string | null
  trailerUrl?: string | null
  isActive?: boolean
}

export interface AdminMovieDto {
  id: number
  title: string
  description: string | null
  durationMinutes: number
  certification: string | null
  rating: number | null
  votesCount: number
  releaseDate: string
  posterUrl: string | null
  trailerUrl: string | null
  isActive: boolean
  genres: GenreDto[]
  languages: LanguageDto[]
  formats: FormatDto[]
  cast: MovieCastDto[]
}

export interface TheaterRequest {
  cityId: number
  name: string
  area?: string | null
  address: string
  timezone: string
  logoUrl?: string | null
  allowsCancellation?: boolean
  isActive?: boolean
}

export interface AdminTheaterDto {
  id: number
  cityId: number
  cityName: string
  cityState: string
  name: string
  area: string | null
  address: string
  timezone: string
  logoUrl: string | null
  allowsCancellation: boolean
  isActive: boolean
}

export interface ScreenRequest {
  theaterId: number
  name: string
  soundType?: string | null
  formatIds: number[]
}

export interface AdminScreenDto {
  id: number
  theaterId: number
  theaterName: string
  name: string
  totalSeats: number
  soundType: string | null
  formats: FormatDto[]
}

export interface SeatCategoryRequest {
  name: string
  defaultMultiplier: number
  displayOrder?: number
}

export interface SeatCategoryDto {
  id: number
  name: string
  defaultMultiplier: number
  displayOrder: number
}

export interface BulkSeatsRequest {
  rowLabel: string
  colFrom: number
  colTo: number
  seatCategoryId: number
}

export interface SeatDto {
  id: number
  screenId: number
  seatCategoryId: number
  seatCategoryName: string
  defaultMultiplier: number
  seatNumber: string
  seatRow: string
  seatCol: number
  isActive: boolean
}

export interface BulkSeatsResponse {
  screenId: number
  createdCount: number
  totalActiveSeats: number
  createdSeats: SeatDto[]
}

export interface SeatToggleRequest {
  isActive: boolean
}
