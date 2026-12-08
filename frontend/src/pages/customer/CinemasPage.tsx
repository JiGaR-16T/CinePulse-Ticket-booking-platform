import { useCallback, useMemo, useState } from 'react'
import { getTheatersByCity } from '../../api'
import { useCity } from '../../app/city-context'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { AppIcon } from '../../components/ui/AppIcon'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Skeleton } from '../../components/ui/Skeleton'
import { TheatreCard } from '../../features/discovery/TheatreCard'
import { useAsync } from '../../hooks/useAsync'
import { useDebounce } from '../../hooks/useDebounce'
import { cn } from '../../lib/classNames'
import type { TheaterSummaryDto } from '../../types'

export function CinemasPage() {
  const { selectedCity, openCityModal } = useCity()
  const { showToast } = useToast()
  const [searchQuery, setSearchQuery] = useState('')
  const [viewMode, setViewMode] = useState<'grid' | 'area'>('grid')
  const [compareIds, setCompareIds] = useState<number[]>([])
  const [compareOpen, setCompareOpen] = useState(false)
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

  const groupedByArea = useMemo(() => {
    const map = new Map<string, TheaterSummaryDto[]>()
    for (const theater of theaters ?? []) {
      const areaKey = theater.area?.trim() || 'Other Locations'
      const list = map.get(areaKey) ?? []
      list.push(theater)
      map.set(areaKey, list)
    }
    return Array.from(map.entries())
  }, [theaters])

  const comparedTheaters = useMemo(
    () => (theaters ?? []).filter((t) => compareIds.includes(t.id)),
    [theaters, compareIds],
  )

  const toggleCompare = (theaterId: number) => {
    setCompareIds((prev) => {
      if (prev.includes(theaterId)) {
        return prev.filter((id) => id !== theaterId)
      }
      if (prev.length >= 3) {
        showToast({ title: 'You can compare up to 3 cinemas at once', variant: 'info' })
        return prev
      }
      return [...prev, theaterId]
    })
  }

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

        <div className="flex flex-wrap items-center gap-2.5">
          <div className="inline-flex rounded-xl border border-border bg-surface p-1">
            <button
              type="button"
              onClick={() => setViewMode('grid')}
              aria-pressed={viewMode === 'grid'}
              className={cn(
                'rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors',
                viewMode === 'grid'
                  ? 'bg-crimson text-text-inverse'
                  : 'text-text-secondary hover:text-text-primary',
              )}
            >
              Grid
            </button>
            <button
              type="button"
              onClick={() => setViewMode('area')}
              aria-pressed={viewMode === 'area'}
              className={cn(
                'rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors',
                viewMode === 'area'
                  ? 'bg-crimson text-text-inverse'
                  : 'text-text-secondary hover:text-text-primary',
              )}
            >
              By Area
            </button>
          </div>

          {compareIds.length > 0 && (
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => setCompareOpen(true)}
            >
              <AppIcon name="sliders" size={14} />
              <span>Compare ({compareIds.length})</span>
            </Button>
          )}

          <div className="w-full sm:w-64">
            <Input
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search by cinema or area"
              aria-label="Search by cinema or area"
            />
          </div>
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
      ) : theaters && viewMode === 'area' ? (
        <div className="space-y-6">
          {groupedByArea.map(([areaName, areaTheaters]) => (
            <section key={areaName} className="space-y-3">
              <div className="flex items-center justify-between border-b border-border pb-2">
                <h2 className="font-display text-base font-bold text-text-primary">{areaName}</h2>
                <Badge variant="neutral">{areaTheaters.length} cinema(s)</Badge>
              </div>
              <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
                {areaTheaters.map((theater) => (
                  <div key={theater.id} className="space-y-2">
                    <TheatreCard theater={theater} />
                    <button
                      type="button"
                      onClick={() => toggleCompare(theater.id)}
                      className={cn(
                        'text-xs font-semibold',
                        compareIds.includes(theater.id) ? 'text-crimson' : 'text-text-secondary hover:text-crimson',
                      )}
                    >
                      {compareIds.includes(theater.id) ? '✓ Selected to Compare' : '+ Compare Cinema'}
                    </button>
                  </div>
                ))}
              </div>
            </section>
          ))}
        </div>
      ) : theaters ? (
        <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
          {theaters.map((theater) => (
            <div key={theater.id} className="space-y-2">
              <TheatreCard theater={theater} />
              <button
                type="button"
                onClick={() => toggleCompare(theater.id)}
                className={cn(
                  'text-xs font-semibold',
                  compareIds.includes(theater.id) ? 'text-crimson' : 'text-text-secondary hover:text-crimson',
                )}
              >
                {compareIds.includes(theater.id) ? '✓ Selected to Compare' : '+ Compare Cinema'}
              </button>
            </div>
          ))}
        </div>
      ) : null}

      <Modal
        open={compareOpen}
        onClose={() => setCompareOpen(false)}
        title={`Compare Cinemas (${comparedTheaters.length})`}
        size="lg"
      >
        {comparedTheaters.length === 0 ? (
          <p className="text-sm text-text-secondary">Select cinemas to compare.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-border text-text-secondary">
                  <th className="py-2 pr-3 font-semibold">Feature</th>
                  {comparedTheaters.map((t) => (
                    <th key={t.id} className="py-2 pr-3 font-bold text-text-primary">
                      {t.name}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                <tr>
                  <td className="py-2 pr-3 font-medium text-text-secondary">Area</td>
                  {comparedTheaters.map((t) => (
                    <td key={t.id} className="py-2 pr-3 text-text-primary">
                      {t.area || '—'}
                    </td>
                  ))}
                </tr>
                <tr>
                  <td className="py-2 pr-3 font-medium text-text-secondary">Screens</td>
                  {comparedTheaters.map((t) => (
                    <td key={t.id} className="py-2 pr-3 text-text-primary">
                      {t.screenCount}
                    </td>
                  ))}
                </tr>
                <tr>
                  <td className="py-2 pr-3 font-medium text-text-secondary">Formats</td>
                  {comparedTheaters.map((t) => (
                    <td key={t.id} className="py-2 pr-3 text-text-primary">
                      {t.supportedFormats.join(', ') || 'Standard'}
                    </td>
                  ))}
                </tr>
                <tr>
                  <td className="py-2 pr-3 font-medium text-text-secondary">Sound</td>
                  {comparedTheaters.map((t) => (
                    <td key={t.id} className="py-2 pr-3 text-text-primary">
                      {t.soundTypes.join(', ') || 'Standard'}
                    </td>
                  ))}
                </tr>
                <tr>
                  <td className="py-2 pr-3 font-medium text-text-secondary">Cancellation</td>
                  {comparedTheaters.map((t) => (
                    <td key={t.id} className="py-2 pr-3 text-text-primary">
                      {t.allowsCancellation ? 'Supported' : 'Not available'}
                    </td>
                  ))}
                </tr>
              </tbody>
            </table>
          </div>
        )}
      </Modal>
    </div>
  )
}

export default CinemasPage
