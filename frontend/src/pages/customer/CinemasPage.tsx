import { useCallback, useState } from 'react'
import { getTheatersByCity } from '../../api'
import { useCity } from '../../app/city-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Skeleton } from '../../components/ui/Skeleton'
import { TheatreCard } from '../../features/discovery/TheatreCard'
import { useAsync } from '../../hooks/useAsync'
import { useDebounce } from '../../hooks/useDebounce'
import type { TheaterSummaryDto } from '../../types'

export function CinemasPage() {
  const { selectedCity, openCityModal } = useCity()
  const [searchQuery, setSearchQuery] = useState('')
  const debouncedSearch = useDebounce(searchQuery.trim(), 250)

  const loadTheaters = useCallback(
    (signal: AbortSignal) => {
      if (!selectedCity) {
        return Promise.resolve([] as TheaterSummaryDto[])
      }
      return getTheatersByCity(
        selectedCity.id,
        debouncedSearch.length > 0 ? debouncedSearch : undefined,
        signal,
      )
    },
    [selectedCity, debouncedSearch],
  )

  const {
    data: theaters,
    error,
    loading,
    refetch,
  } = useAsync<TheaterSummaryDto[]>(loadTheaters, [selectedCity?.id, debouncedSearch], {
    enabled: Boolean(selectedCity),
  })

  if (!selectedCity) {
    return (
      <div className="py-10">
        <EmptyState
          title="Select a city to view cinemas"
          description="Pick your city to discover active theatres, sound formats, and scheduled showtimes."
          action={<Button onClick={openCityModal}>Select City</Button>}
        />
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-text-primary">
            Cinemas in {selectedCity.name}
          </h1>
          <div className="mt-1 flex items-center gap-2">
            <Badge variant="neutral">
              {selectedCity.name}, {selectedCity.state}
            </Badge>
            <button
              type="button"
              onClick={openCityModal}
              className="text-xs font-semibold text-crimson hover:underline"
            >
              Change City
            </button>
          </div>
        </div>

        <div className="w-full sm:w-72">
          <Input
            type="search"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Search by cinema or area"
            aria-label="Search by cinema or area"
          />
        </div>
      </div>

      {loading ? (
        <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3" aria-busy="true">
          {Array.from({ length: 6 }).map((_, idx) => (
            <Skeleton key={idx} className="h-44 w-full rounded-xl" />
          ))}
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load cinemas"
          error={error}
          onRetry={refetch}
        />
      ) : theaters && theaters.length === 0 ? (
        <EmptyState
          title={`No cinemas listed in ${selectedCity.name}${
            debouncedSearch ? ` matching '${debouncedSearch}'` : ''
          }`}
          description="Try a different search query or change your selected city."
          action={
            debouncedSearch ? (
              <Button variant="secondary" onClick={() => setSearchQuery('')}>
                Clear Search
              </Button>
            ) : (
              <Button variant="secondary" onClick={openCityModal}>
                Change City
              </Button>
            )
          }
        />
      ) : theaters ? (
        <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
          {theaters.map((theater) => (
            <TheatreCard key={theater.id} theater={theater} />
          ))}
        </div>
      ) : null}
    </div>
  )
}

export default CinemasPage
