import { useCallback, useMemo, useRef, useState } from 'react'
import { getCities } from '../../api'
import { useCity } from '../../app/city-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { BottomSheet } from '../../components/ui/BottomSheet'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { Spinner } from '../../components/ui/Spinner'
import { useAsync } from '../../hooks/useAsync'
import { useDebounce } from '../../hooks/useDebounce'
import { useMediaQuery } from '../../hooks/useMediaQuery'
import { findNearestCity } from '../../lib/cityGeo'
import { cn } from '../../lib/classNames'
import { normalizeApiError, SERVER_UNREACHABLE_MESSAGE } from '../../lib/errors'
import { detectCurrentCoordinates } from '../../platform'
import type { CityDto } from '../../types'

export function CitySelectorModal() {
  const isDesktop = useMediaQuery('(min-width: 768px)')
  const { selectedCity, setSelectedCity, isCityModalOpen, closeCityModal } = useCity()
  const [query, setQuery] = useState('')
  const [geoNotice, setGeoNotice] = useState<{ text: string; isError: boolean } | null>(null)
  const [detecting, setDetecting] = useState(false)
  const cachedAllCitiesRef = useRef<CityDto[] | null>(null)
  const debouncedQuery = useDebounce(query.trim(), 250)

  const fetchCities = useCallback(async () => {
    const result = await getCities(debouncedQuery.length > 0 ? debouncedQuery : undefined)
    if (debouncedQuery.length === 0 && result.length > 0) {
      cachedAllCitiesRef.current = result
    }
    return result
  }, [debouncedQuery])

  const { data: cities, error, loading, refetch } = useAsync<CityDto[]>(
    fetchCities,
    [debouncedQuery, isCityModalOpen],
    { enabled: isCityModalOpen },
  )

  const popularCities = useMemo(
    () => (cities ?? []).filter((c) => c.isPopular),
    [cities],
  )

  const sortedAllCities = useMemo(
    () =>
      [...(cities ?? [])].sort((a, b) =>
        `${a.name}, ${a.state}`.localeCompare(`${b.name}, ${b.state}`),
      ),
    [cities],
  )

  const handleSelectCity = (city: CityDto) => {
    setSelectedCity({ id: city.id, name: city.name, state: city.state })
    setQuery('')
    setGeoNotice(null)
    closeCityModal()
  }

  const handleDetectLocation = async () => {
    if (detecting) return
    setDetecting(true)
    setGeoNotice(null)

    try {
      let candidateCities: CityDto[] | null =
        cachedAllCitiesRef.current && cachedAllCitiesRef.current.length > 0
          ? cachedAllCitiesRef.current
          : cities && cities.length > 0
            ? cities
            : null

      if (!candidateCities) {
        if (error?.isNetworkError) {
          setGeoNotice({
            text: `Can't reach server — ${SERVER_UNREACHABLE_MESSAGE}`,
            isError: true,
          })
          return
        }
        try {
          const loaded = await getCities()
          if (loaded.length > 0) {
            cachedAllCitiesRef.current = loaded
            candidateCities = loaded
          }
        } catch (err: unknown) {
          const apiErr = normalizeApiError(err)
          setGeoNotice({
            text: apiErr.isNetworkError
              ? `Can't reach server — ${SERVER_UNREACHABLE_MESSAGE}`
              : apiErr.detail,
            isError: true,
          })
          return
        }
      }

      if (!candidateCities || candidateCities.length === 0) {
        setGeoNotice({
          text: 'No serviceable cities are available right now. Please try again later.',
          isError: true,
        })
        return
      }

      const geoResult = await detectCurrentCoordinates()
      if (!geoResult.ok) {
        setGeoNotice({ text: geoResult.message, isError: true })
        return
      }

      const match = findNearestCity(candidateCities, geoResult.coords)
      if (!match) {
        setGeoNotice({
          text: 'Could not match a serviceable city. Please search for your city below.',
          isError: true,
        })
        return
      }

      setGeoNotice({
        text: `Detected nearest city: ${match.city.name}.`,
        isError: false,
      })
      handleSelectCity(match.city)
    } finally {
      setDetecting(false)
    }
  }

  const dismissible = selectedCity !== null

  const body = (
    <div className="space-y-4">
      {!dismissible && (
        <p className="rounded-lg bg-warning-bg px-3 py-2 text-xs font-medium text-warning">
          Select a city to view movies, cinemas, and showtimes near you.
        </p>
      )}

      <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
        <div className="flex-1">
          <Input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search for your city…"
            aria-label="Search for your city"
          />
        </div>
        <Button
          variant="secondary"
          size="sm"
          onClick={() => void handleDetectLocation()}
          disabled={detecting}
        >
          {detecting ? 'Detecting Location…' : 'Detect Current Location'}
        </Button>
      </div>

      {geoNotice && (
        <p
          role={geoNotice.isError ? 'alert' : 'status'}
          className={cn(
            'rounded-lg px-3 py-2 text-xs font-medium',
            geoNotice.isError
              ? 'border border-danger/30 bg-danger-bg text-danger'
              : 'text-text-secondary',
          )}
        >
          {geoNotice.text}
        </p>
      )}

      {loading && (
        <div className="space-y-3" aria-busy="true">
          <div className="flex items-center gap-2 text-xs text-text-secondary">
            <Spinner size="sm" label="Loading cities" />
            <span>Loading cities…</span>
          </div>
          <div className="grid grid-cols-3 gap-2 md:grid-cols-4">
            {Array.from({ length: 6 }).map((_, idx) => (
              <Skeleton key={idx} className="h-12 w-full" />
            ))}
          </div>
        </div>
      )}

      {!loading && error && (
        <ErrorState
          title="Unable to load cities"
          error={error}
          onRetry={refetch}
        />
      )}

      {!loading && !error && sortedAllCities.length === 0 && (
        <EmptyState
          title={`No serviceable cities match '${query.trim()}'`}
          action={
            <Button variant="secondary" size="sm" onClick={() => setQuery('')}>
              Clear Search
            </Button>
          }
        />
      )}

      {!loading && !error && sortedAllCities.length > 0 && (
        <div className="space-y-5">
          {popularCities.length > 0 && (
            <section aria-label="Popular Cities" className="space-y-2">
              <h3 className="text-xs font-bold tracking-wide text-text-secondary uppercase">
                Popular Cities
              </h3>
              <div className="grid grid-cols-3 gap-2 md:grid-cols-4">
                {popularCities.map((city) => {
                  const isActive = selectedCity?.id === city.id
                  return (
                    <button
                      key={city.id}
                      type="button"
                      onClick={() => handleSelectCity(city)}
                      className={cn(
                        'flex flex-col items-center justify-center rounded-xl border px-2 py-2.5 text-center text-xs font-semibold transition-colors',
                        isActive
                          ? 'border-crimson bg-crimson-soft text-crimson'
                          : 'border-border bg-surface text-text-primary hover:border-crimson/50',
                      )}
                    >
                      <span>{city.name}</span>
                      <span className="text-[10px] font-normal text-text-muted">
                        {city.state}
                      </span>
                    </button>
                  )
                })}
              </div>
            </section>
          )}

          <section aria-label="All Cities" className="space-y-2">
            <h3 className="text-xs font-bold tracking-wide text-text-secondary uppercase">
              All Cities
            </h3>
            <ul className="divide-y divide-border rounded-xl border border-border bg-surface">
              {sortedAllCities.map((city) => {
                const isActive = selectedCity?.id === city.id
                return (
                  <li key={city.id}>
                    <button
                      type="button"
                      onClick={() => handleSelectCity(city)}
                      className="flex w-full items-center justify-between px-3.5 py-2.5 text-left text-sm hover:bg-surface-subtle"
                    >
                      <span>
                        <span className="font-semibold text-text-primary">{city.name}</span>
                        <span className="text-text-secondary">, {city.state}</span>
                      </span>
                      {isActive && (
                        <span className="text-xs font-bold text-crimson" aria-label="Selected">
                          ✓ Selected
                        </span>
                      )}
                    </button>
                  </li>
                )
              })}
            </ul>
          </section>
        </div>
      )}
    </div>
  )

  if (isDesktop) {
    return (
      <Modal
        open={isCityModalOpen}
        onClose={closeCityModal}
        title="Select Your City"
        size="lg"
        dismissible={dismissible}
        closeOnBackdropClick={dismissible}
      >
        {body}
      </Modal>
    )
  }

  return (
    <BottomSheet
      open={isCityModalOpen}
      onClose={closeCityModal}
      title="Select Your City"
      dismissible={dismissible}
    >
      {body}
    </BottomSheet>
  )
}
