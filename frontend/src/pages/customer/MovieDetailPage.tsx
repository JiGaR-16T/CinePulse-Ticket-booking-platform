import { type CSSProperties, useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import {
  createMovieReview,
  deleteMovieReview,
  filterMovies,
  getMovieDetail,
  getMovieReviews,
  getPublicOffers,
  updateMovieReview,
} from '../../api'
import { useAuth } from '../../app/auth-context'
import { useCity } from '../../app/city-context'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Skeleton, SkeletonText } from '../../components/ui/Skeleton'
import { ChipList } from '../../features/discovery/ChipList'
import { MovieGrid } from '../../features/discovery/MovieGrid'
import { PosterImage } from '../../features/discovery/PosterImage'
import { TrailerButton } from '../../features/discovery/TrailerButton'
import { extractAmbientPalette, isAmbientGlowEnabled } from '../../lib/ambientColor'
import { RatingBadge } from '../../features/discovery/RatingBadge'
import { CastCarousel } from '../../features/movies/CastCarousel'
import { ReviewForm } from '../../features/movies/ReviewForm'
import { ReviewList } from '../../features/movies/ReviewList'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { formatDuration } from '../../lib/format'
import { useWatchlist } from '../../lib/watchlist'
import type {
  ApiError,
  CouponPublicDto,
  MovieCardDto,
  MovieDetailDto,
  PageResponse,
  ReviewDto,
} from '../../types'

export function MovieDetailPage() {
  const { id } = useParams<{ id: string }>()
  const movieId = Number.parseInt(id ?? '', 10)
  const validMovieId = Number.isInteger(movieId) && movieId > 0

  const { status: authStatus } = useAuth()
  const { selectedCity } = useCity()
  const { showToast } = useToast()
  const { isSaved, toggle: toggleWatchlist } = useWatchlist()

  const [reviewPage, setReviewPage] = useState(0)

  const [reviewFormMode, setReviewFormMode] = useState<'create' | 'edit'>('create')
  const [editingReview, setEditingReview] = useState<ReviewDto | null>(null)
  const [reviewNotice, setReviewNotice] = useState<string | null>(null)
  const [reviewSubmitError, setReviewSubmitError] = useState<ApiError | null>(null)
  const [submittingReview, setSubmittingReview] = useState(false)
  const [deletingId, setDeletingId] = useState<number | null>(null)
  const [ambientStyle, setAmbientStyle] = useState<CSSProperties>({})

  const loadMovie = useCallback(
    (signal: AbortSignal) => getMovieDetail(movieId, selectedCity?.id, signal),
    [movieId, selectedCity?.id],
  )

  const loadReviews = useCallback(
    (signal: AbortSignal) => getMovieReviews(movieId, reviewPage, 5, signal),
    [movieId, reviewPage],
  )

  const loadOffers = useCallback((signal: AbortSignal) => getPublicOffers(signal), [])

  const loadRelated = useCallback(
    (signal: AbortSignal) =>
      filterMovies(
        { cityId: selectedCity?.id, status: 'NOW_SHOWING', page: 0, size: 6, sort: 'POPULARITY' },
        signal,
      ),
    [selectedCity?.id],
  )

  const {
    data: movie,
    error: movieError,
    loading: movieLoading,
    refetch: refetchMovie,
  } = useAsync<MovieDetailDto>(loadMovie, [movieId, selectedCity?.id], {
    enabled: validMovieId,
  })

  const {
    data: reviewsPage,
    error: reviewsError,
    loading: reviewsLoading,
    refetch: refetchReviews,
  } = useAsync<PageResponse<ReviewDto>>(loadReviews, [movieId, reviewPage, authStatus], {
    enabled: validMovieId,
  })

  const { data: offers } = useAsync<CouponPublicDto[]>(loadOffers, [])
  const { data: relatedPage } = useAsync<PageResponse<MovieCardDto>>(
    loadRelated,
    [selectedCity?.id],
    { enabled: validMovieId },
  )

  useEffect(() => {
    if (!movie?.posterUrl || !isAmbientGlowEnabled()) {
      return
    }
    let cancelled = false
    void extractAmbientPalette(movie.posterUrl).then((palette) => {
      if (cancelled) return
      setAmbientStyle({
        ['--ambient-accent' as string]: palette.accentHex,
        ['--ambient-glow' as string]: palette.glowRgba,
      })
    })
    return () => {
      cancelled = true
    }
  }, [movie?.posterUrl])

  const handleShare = async () => {
    const shareUrl = window.location.href
    try {
      if (navigator.share && movie) {
        await navigator.share({ title: movie.title, url: shareUrl })
      } else if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(shareUrl)
      }
      showToast({ title: 'Movie link copied to clipboard', variant: 'success' })
    } catch {
      showToast({ title: 'Unable to copy link', variant: 'info' })
    }
  }

  const findExistingOwnReview = async (): Promise<ReviewDto | null> => {
    const onCurrent = reviewsPage?.content.find((r) => r.mine)
    if (onCurrent) return onCurrent
    try {
      const scan = await getMovieReviews(movieId, 0, 50)
      return scan.content.find((r) => r.mine) ?? null
    } catch {
      return null
    }
  }

  const handleReviewSubmit = async (payload: { rating: number; comment: string | null }) => {
    setReviewSubmitError(null)
    setReviewNotice(null)
    setSubmittingReview(true)

    try {
      if (reviewFormMode === 'edit' && editingReview) {
        await updateMovieReview(movieId, editingReview.id, payload)
        setReviewFormMode('create')
        setEditingReview(null)
        showToast({ title: 'Review updated', variant: 'success' })
      } else {
        await createMovieReview(movieId, payload)
        showToast({ title: 'Review submitted', variant: 'success' })
      }
      refetchReviews()
      refetchMovie()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      if (apiErr.status === 409 && reviewFormMode === 'create') {
        const own = await findExistingOwnReview()
        if (own) {
          setEditingReview(own)
          setReviewFormMode('edit')
          setReviewNotice(
            'You already reviewed this movie — switched to edit mode for your existing review.',
          )
        } else {
          setReviewSubmitError(apiErr)
        }
      } else {
        setReviewSubmitError(apiErr)
      }
    } finally {
      setSubmittingReview(false)
    }
  }

  const handleDeleteOwnReview = async (reviewId: number) => {
    setDeletingId(reviewId)
    try {
      await deleteMovieReview(movieId, reviewId)
      if (editingReview?.id === reviewId) {
        setEditingReview(null)
        setReviewFormMode('create')
      }
      showToast({ title: 'Review deleted', variant: 'info' })
      refetchReviews()
      refetchMovie()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      showToast({
        title: 'Unable to delete review',
        description: apiErr.detail,
        variant: 'danger',
      })
    } finally {
      setDeletingId(null)
    }
  }

  if (!validMovieId || movieError?.status === 404) {
    return (
      <div className="mx-auto max-w-lg py-12 text-center">
        <Card>
          <p className="text-sm font-semibold text-crimson">404</p>
          <h1 className="mt-2 text-2xl font-bold text-text-primary">Movie not found</h1>
          <p className="mt-2 text-sm text-text-secondary">
            The movie you requested does not exist or is no longer active.
          </p>
          <div className="mt-6">
            <Link
              to="/movies"
              className="inline-flex items-center rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
            >
              Browse All Movies
            </Link>
          </div>
        </Card>
      </div>
    )
  }

  if (movieLoading) {
    return (
      <div className="space-y-6" aria-busy="true">
        <Skeleton className="h-72 w-full rounded-2xl" />
        <SkeletonText lines={5} />
      </div>
    )
  }

  if (movieError || !movie) {
    return (
      <ErrorState
        title="Unable to load movie details"
        error={movieError}
        onRetry={refetchMovie}
      />
    )
  }

  const isComingSoon = movie.derivedStatus === 'COMING_SOON'
  const saved = isSaved(movie.id)
  const directors = movie.cast.filter((member) => member.roleType === 'DIRECTOR')
  const relatedMovies = (relatedPage?.content ?? []).filter((m) => m.id !== movie.id).slice(0, 5)
  const statusBadgeText =
    movie.derivedStatus === 'NOW_SHOWING'
      ? 'In Cinemas'
      : movie.derivedStatus === 'COMING_SOON'
        ? 'Coming Soon'
        : selectedCity
          ? `No upcoming shows in ${selectedCity.name}`
          : 'No upcoming shows'

  return (
    <div className="space-y-8 pb-16 md:pb-0">
      <section
        aria-label="Movie overview"
        style={isAmbientGlowEnabled() ? ambientStyle : undefined}
        className="relative left-1/2 right-1/2 -ml-[50vw] -mr-[50vw] -mt-6 w-screen overflow-hidden border-b border-white/10 bg-[#070910] text-text-inverse shadow-[0_28px_70px_-20px_var(--ambient-glow,rgba(190,18,60,0.38))] transition-shadow duration-500"
      >
        {(movie.backdropUrl || movie.posterUrl) && (
          <img
            src={movie.backdropUrl || movie.posterUrl || undefined}
            alt=""
            aria-hidden="true"
            className={cn(
              'pointer-events-none absolute inset-0 h-full w-full scale-105 object-cover object-center opacity-70 transition-transform duration-700',
              !movie.backdropUrl && 'scale-110 blur-md opacity-55',
            )}
          />
        )}
        {/* Multi-layer cinematic vignettes for depth & readability */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-gradient-to-r from-[#070910] via-[#070910]/80 to-[#070910]/15"
        />
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-gradient-to-t from-canvas via-transparent to-[#070910]/55"
        />
        <div
          aria-hidden="true"
          style={{
            background:
              'radial-gradient(circle at 22% 50%, var(--ambient-glow, rgba(248,68,100,0.28)), transparent 58%)',
          }}
          className="pointer-events-none absolute inset-0 opacity-80"
        />

        <div className="relative z-10 mx-auto flex min-h-[440px] max-w-7xl flex-col justify-center gap-8 px-4 py-10 sm:px-6 md:min-h-[500px] md:flex-row md:items-center md:gap-10 md:px-8 md:py-14">
          {/* 3D Floating Poster Card */}
          <div className="group mx-auto w-48 shrink-0 [perspective:1100px] md:mx-0 md:w-60">
            <div className="relative rounded-2xl bg-white/10 p-1.5 ring-1 ring-white/25 backdrop-blur-md shadow-[0_32px_68px_-14px_rgba(0,0,0,0.9),0_0_48px_-12px_var(--ambient-glow,rgba(248,68,100,0.5))] transition-transform duration-500 ease-out [transform:rotateY(10deg)_rotateX(2deg)] group-hover:[transform:rotateY(2deg)_rotateX(0deg)_scale(1.03)]">
              <PosterImage
                src={movie.posterUrl}
                title={movie.title}
                alt={`${movie.title} poster`}
                aspect="poster"
                isDemo={movie.metadataSource === 'DEMO'}
                className="rounded-xl shadow-2xl"
              />
            </div>
          </div>

          <div className="flex flex-1 flex-col justify-between gap-5">
            <div className="space-y-3.5">
              <div className="flex flex-wrap items-center gap-2">
                <Badge variant={isComingSoon ? 'warning' : 'crimson'}>
                  {statusBadgeText}
                </Badge>
                {movie.certification && <Badge variant="neutral">{movie.certification}</Badge>}
              </div>

              <h1 className="font-display text-3xl font-extrabold tracking-tight drop-shadow-[0_4px_18px_rgba(0,0,0,0.65)] md:text-5xl">
                {movie.title}
              </h1>

              <div className="flex flex-wrap items-center gap-3 text-sm">
                <RatingBadge rating={movie.rating} votesCount={movie.votesCount} />
                <span className="text-text-inverse/90">
                  {formatDuration(movie.durationMinutes)}
                </span>
                <span className="text-text-inverse/90">Release: {movie.releaseDate}</span>
              </div>

              {directors.length > 0 && (
                <p className="text-xs text-text-inverse/80">
                  Directed by{' '}
                  <span className="font-semibold text-text-inverse">
                    {directors.map((d) => d.personName).join(', ')}
                  </span>
                </p>
              )}

              <div className="space-y-2">
                <ChipList items={movie.languages} variant="neutral" />
                <ChipList items={[...movie.formats, ...movie.genres]} variant="neutral" />
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-3 pt-2">
              {isComingSoon ? (
                <div className="space-y-1">
                  <Button disabled size="lg">
                    Book Tickets
                  </Button>
                  <p className="text-xs font-medium text-warning">
                    Releasing on {movie.releaseDate}
                  </p>
                </div>
              ) : (
                <Link
                  to={`/movies/${movie.id}/showtimes`}
                  className="inline-flex min-h-11 items-center rounded-xl bg-crimson px-6 py-2.5 text-sm font-semibold text-text-inverse shadow-[0_12px_28px_-6px_rgba(248,68,100,0.6)] ring-1 ring-white/20 transition-all hover:-translate-y-0.5 hover:bg-crimson-hover"
                >
                  Book Tickets
                </Link>
              )}

              <TrailerButton
                movieTitle={movie.title}
                trailerUrl={movie.trailerUrl}
                trailerWatchUrl={movie.trailerWatchUrl}
                trailerSearchUrl={movie.trailerSearchUrl}
                variant="ghost"
                className="min-h-11 rounded-xl border border-white/20 bg-white/10 px-4 py-2.5 text-sm font-semibold text-white backdrop-blur-md transition-all hover:-translate-y-0.5 hover:bg-white/20"
              />

              <Button
                variant="secondary"
                className="min-h-11 rounded-xl border border-white/20 bg-white/10 text-white backdrop-blur-md transition-all hover:-translate-y-0.5 hover:bg-white/20"
                onClick={() => {
                  const added = toggleWatchlist(movie.id)
                  showToast({
                    title: added
                      ? `Saved "${movie.title}" to Watchlist`
                      : `Removed "${movie.title}" from Watchlist`,
                    variant: 'info',
                  })
                }}
              >
                <AppIcon name="bookmark" size={15} />
                <span>{saved ? 'In Watchlist' : 'Watchlist'}</span>
              </Button>

              <Button
                variant="secondary"
                className="min-h-11 rounded-xl border border-white/20 bg-white/10 text-white backdrop-blur-md transition-all hover:-translate-y-0.5 hover:bg-white/20"
                onClick={() => void handleShare()}
              >
                <AppIcon name="share" size={15} />
                <span>Share</span>
              </Button>
            </div>
          </div>
        </div>
      </section>

      <div className="grid gap-8 lg:grid-cols-3">
        <div className="space-y-8 lg:col-span-2">
          <section aria-label="About the Movie" className="space-y-3">
            <h2 className="text-lg font-bold text-text-primary">About the Movie</h2>
            <p className="text-sm leading-relaxed text-text-secondary">
              {movie.description || 'Synopsis details are unavailable for this release.'}
            </p>
            <div className="flex items-center gap-2.5 rounded-xl border border-border bg-surface-subtle px-3.5 py-2.5 text-xs text-text-secondary">
              <AppIcon name="info" size={15} className="text-crimson" />
              <span>
                Check individual theatre listings for wheelchair access, sound formats, and M-Ticket
                support.
              </span>
            </div>
          </section>

          <CastCarousel cast={movie.cast} />

          <section aria-label="Top Reviews" className="space-y-4">
            <div className="flex items-center justify-between gap-2">
              <h2 className="text-lg font-bold text-text-primary">Top Reviews</h2>
              <RatingBadge rating={movie.rating} votesCount={movie.votesCount} />
            </div>
            {movie.votesCount > 0 && (
              <div className="flex flex-wrap gap-2" aria-label="Audience highlights">
                {movie.rating !== null && (
                  <span className="inline-flex items-center gap-1 rounded-full border border-border bg-surface px-3 py-1 text-xs font-medium text-text-secondary">
                    <AppIcon name="sparkles" size={12} className="text-crimson" />
                    <span>Audience Rated {movie.rating.toFixed(1)}/10</span>
                  </span>
                )}
                <span className="inline-flex items-center rounded-full border border-border bg-surface px-3 py-1 text-xs font-medium text-text-secondary">
                  {movie.votesCount.toLocaleString()} verified votes
                </span>
              </div>
            )}

            {authStatus === 'authenticated' ? (
              <ReviewForm
                key={`${reviewFormMode}-${editingReview?.id ?? 'new'}`}
                mode={reviewFormMode}
                initialRating={editingReview?.rating ?? 8}
                initialComment={editingReview?.comment ?? ''}
                submitting={submittingReview}
                serverError={reviewSubmitError}
                notice={reviewNotice}
                onSubmit={handleReviewSubmit}
                onCancelEdit={() => {
                  setReviewFormMode('create')
                  setEditingReview(null)
                  setReviewNotice(null)
                  setReviewSubmitError(null)
                }}
              />
            ) : (
              <Card padding="sm" className="flex flex-wrap items-center justify-between gap-3">
                <p className="text-sm text-text-secondary">
                  Sign in to share your rating and review.
                </p>
                <Link
                  to={`/login?next=${encodeURIComponent(`/movies/${movie.id}`)}`}
                  className="rounded-lg bg-crimson px-4 py-2 text-xs font-semibold text-text-inverse hover:bg-crimson-hover"
                >
                  Write a Review
                </Link>
              </Card>
            )}

            {reviewsLoading ? (
              <SkeletonText lines={4} />
            ) : reviewsError ? (
              <ErrorState
                title="Unable to load reviews"
                error={reviewsError}
                onRetry={refetchReviews}
              />
            ) : reviewsPage ? (
              <ReviewList
                pageData={reviewsPage}
                onPageChange={setReviewPage}
                onEditOwn={(review) => {
                  setEditingReview(review)
                  setReviewFormMode('edit')
                  setReviewNotice(null)
                  setReviewSubmitError(null)
                }}
                onDeleteOwn={(rid) => void handleDeleteOwnReview(rid)}
                deletingId={deletingId}
              />
            ) : null}
          </section>
        </div>

        <aside aria-label="Eligible Offers" className="space-y-4">
          <Card className="space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold text-text-primary">Eligible Offers</h2>
              <Link to="/offers" className="text-xs font-semibold text-crimson hover:underline">
                View all ›
              </Link>
            </div>
            {offers && offers.length > 0 ? (
              <ul className="space-y-2.5">
                {offers.slice(0, 3).map((offer) => (
                  <li
                    key={offer.id}
                    className="rounded-lg border border-border bg-surface-subtle p-3 text-xs"
                  >
                    <p className="font-mono font-bold text-crimson">{offer.code}</p>
                    <p className="mt-1 text-text-primary">{offer.discountDescription}</p>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="text-xs text-text-secondary">
                Check available promo codes during checkout.
              </p>
            )}
          </Card>
        </aside>
      </div>

      {relatedMovies.length > 0 && (
        <section aria-label="Related movies" className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="font-display text-lg font-bold text-text-primary">
              More Movies{selectedCity ? ` in ${selectedCity.name}` : ''}
            </h2>
            <Link to="/movies" className="text-xs font-semibold text-crimson hover:underline">
              Explore Catalog ›
            </Link>
          </div>
          <MovieGrid movies={relatedMovies} cityName={selectedCity?.name} columns="home" />
        </section>
      )}

      {!isComingSoon && (
        <div className="fixed right-0 bottom-16 left-0 z-30 border-t border-border bg-surface p-3 shadow-lg md:hidden">
          <Link
            to={`/movies/${movie.id}/showtimes`}
            className="flex min-h-11 w-full items-center justify-center rounded-lg bg-crimson px-5 py-2.5 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Book Tickets
          </Link>
        </div>
      )}

    </div>
  )
}

export default MovieDetailPage
