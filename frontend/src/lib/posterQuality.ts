/**
 * Measured pixel widths for lower-resolution / blurry posters in `/posters/*.jpg`.
 * Sharp HD posters (>= 720px wide) rank above all lower-resolution posters,
 * and lower-resolution posters are ordered from least blurry to blurriest at the end.
 */
export const LOW_RES_POSTER_WIDTHS: Record<string, number> = {
  '/posters/ra-one.jpg': 666,
  '/posters/krrish-3.jpg': 663,
  '/posters/thunderbolts.jpg': 640,
  '/posters/vision-quest.jpg': 609,
  '/posters/cocktail-2.jpg': 600,
  '/posters/drishyam-2.jpg': 500,
  '/posters/rockstar.jpg': 500,
  '/posters/shershaah.jpg': 480,
  '/posters/drishyam-the-conclusion.jpg': 452,
  '/posters/rrr.jpg': 354,
  '/posters/spiderman-brand-new-day.jpg': 236,
  '/posters/animal.jpg': 236,
  '/posters/bhoot-bangla.jpg': 236,
}

export function isLowResPoster(posterUrl: string | null | undefined): boolean {
  if (!posterUrl) return false
  return posterUrl in LOW_RES_POSTER_WIDTHS
}

export function getPosterQualityScore(posterUrl: string | null | undefined): number {
  if (!posterUrl) return 0
  return LOW_RES_POSTER_WIDTHS[posterUrl] ?? 10000
}

/**
 * Sorts movies so crisp, high-resolution posters appear at the top of the list
 * and lower-resolution / slightly blurry posters appear at the bottom,
 * while preserving the existing relative order among sharp posters.
 */
export function sortMoviesByPosterQuality<T extends { posterUrl?: string | null }>(
  movies: readonly T[],
): T[] {
  return movies
    .map((movie, index) => ({
      movie,
      index,
      score: getPosterQualityScore(movie.posterUrl),
    }))
    .sort((a, b) => b.score - a.score || a.index - b.index)
    .map((entry) => entry.movie)
}
