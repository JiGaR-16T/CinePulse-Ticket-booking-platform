import type { ApiError } from '../../types'

const CONFLICT_HINTS: Record<string, string> = {
  DUPLICATE_CITY: 'A city with this exact name and state already exists.',
  DUPLICATE_GENRE: 'A genre with this name already exists.',
  DUPLICATE_LANGUAGE: 'A language with this code or name already exists.',
  DUPLICATE_FORMAT: 'A format with this code or name already exists.',
  DUPLICATE_THEATER: 'A theatre with this name already exists in the selected city.',
  DUPLICATE_SCREEN: 'A screen with this name already exists in the selected theatre.',
  DUPLICATE_SEAT_CATEGORY: 'A seat category with this name already exists.',
  DUPLICATE_SEAT: 'One or more seats already exist in that row and column range on this screen.',
  SCREEN_FORMAT_IN_USE:
    'Cannot remove a format that is currently referenced by scheduled or historical shows on this screen.',
  SHOW_OVERLAP:
    'This showtime (plus cleaning buffer) overlaps another screening on the same screen.',
  ADMIN_ROLE_CONFLICT:
    'Role change conflicted with concurrent admin updates or last-active-administrator safeguards.',
  FOREIGN_KEY_CONFLICT:
    'This record is referenced by dependent records (e.g., theatres, screens, movies, shows, or bookings). Remove or deactivate dependent items first.',
  DATA_INTEGRITY_CONFLICT:
    'This record is referenced by existing operational records or violates a uniqueness rule.',
  INACTIVE_MOVIE: 'Activate the movie first before scheduling new shows.',
  INACTIVE_THEATER: 'Activate the theatre first before scheduling new shows.',
  UNSUPPORTED_MOVIE_LANGUAGE: 'Select a language linked to the chosen movie.',
  UNSUPPORTED_MOVIE_FORMAT: 'Select a projection format linked to the chosen movie.',
  UNSUPPORTED_SCREEN_FORMAT: 'Select a projection format supported by the chosen screen.',
}

export function formatAdminConflictMessage(error: ApiError, resourceLabel?: string): string {
  const hint = CONFLICT_HINTS[error.code]
  if (error.status === 409) {
    if (hint && !error.detail.toLowerCase().includes(hint.toLowerCase())) {
      return `${error.detail} (${hint})`
    }
    if (!hint && resourceLabel && error.detail === 'Operation conflicts with referenced records') {
      return `${error.detail} (referenced by existing ${resourceLabel} records — deactivate or remove dependents first).`
    }
  }
  return hint && error.status === 409 ? `${error.detail} — ${hint}` : error.detail
}
