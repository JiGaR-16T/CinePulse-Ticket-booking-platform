import { useEffect, useState } from 'react'
import { Button } from '../../components/ui/Button'
import { Drawer } from '../../components/ui/Drawer'
import { Skeleton } from '../../components/ui/Skeleton'
import { cn } from '../../lib/classNames'
import type { CatalogFilterState } from '../../lib/movieFilters'
import type { FormatDto, GenreDto, LanguageDto } from '../../types'

export interface FilterFacetsProps {
  filters: CatalogFilterState
  genres: readonly GenreDto[]
  languages: readonly LanguageDto[]
  formats: readonly FormatDto[]
  metadataLoading: boolean
  metadataError: boolean
  onChange: (patch: Partial<CatalogFilterState>) => void
  onResetAll: () => void
}

const RATING_OPTIONS = [
  { label: 'Any Rating', value: undefined },
  { label: '7.0+ ★', value: 7 },
  { label: '8.0+ ★', value: 8 },
] as const

function FilterSection({
  title,
  onClear,
  hasValue,
  children,
}: {
  title: string
  onClear?: () => void
  hasValue: boolean
  children: React.ReactNode
}) {
  const [expanded, setExpanded] = useState(true)

  return (
    <div className="border-b border-border py-3 last:border-b-0">
      <div className="flex items-center justify-between gap-2">
        <button
          type="button"
          aria-expanded={expanded}
          onClick={() => setExpanded((prev) => !prev)}
          className="flex flex-1 items-center justify-between text-left text-xs font-bold tracking-wide text-text-primary uppercase"
        >
          <span>{title}</span>
          <span aria-hidden="true" className="text-text-muted">
            {expanded ? '−' : '+'}
          </span>
        </button>
        {hasValue && onClear && (
          <button
            type="button"
            onClick={onClear}
            className="text-[11px] font-semibold text-crimson hover:underline"
          >
            Clear
          </button>
        )}
      </div>
      {expanded && <div className="mt-2.5">{children}</div>}
    </div>
  )
}

function FacetControls({
  filters,
  genres,
  languages,
  formats,
  metadataLoading,
  metadataError,
  onChange,
  onResetAll,
}: FilterFacetsProps) {
  return (
    <div className="space-y-1">
      <div className="flex items-center justify-between pb-2">
        <h2 className="text-sm font-bold text-text-primary">Filters</h2>
        <button
          type="button"
          onClick={onResetAll}
          className="text-xs font-semibold text-crimson hover:underline"
        >
          Reset All
        </button>
      </div>

      {metadataError && (
        <p role="status" className="rounded-lg bg-warning-bg px-2.5 py-1.5 text-xs text-warning">
          Filter options unavailable right now — browsing unfiltered.
        </p>
      )}

      <FilterSection
        title="Languages"
        hasValue={filters.languageId !== undefined}
        onClear={() => onChange({ languageId: undefined, page: 0 })}
      >
        {metadataLoading ? (
          <Skeleton className="h-12 w-full" />
        ) : languages.length === 0 ? (
          <p className="text-xs text-text-muted">No options</p>
        ) : (
          <div className="flex flex-wrap gap-1.5">
            {languages.map((lang) => {
              const selected = filters.languageId === lang.id
              return (
                <button
                  key={lang.id}
                  type="button"
                  aria-pressed={selected}
                  onClick={() =>
                    onChange({
                      languageId: selected ? undefined : lang.id,
                      page: 0,
                    })
                  }
                  className={cn(
                    'rounded-full border px-2.5 py-1 text-xs font-medium transition-colors',
                    selected
                      ? 'border-crimson bg-crimson text-text-inverse'
                      : 'border-border bg-surface text-text-primary hover:border-crimson/50',
                  )}
                >
                  {lang.name}
                </button>
              )
            })}
          </div>
        )}
      </FilterSection>

      <FilterSection
        title="Genres"
        hasValue={filters.genreId !== undefined}
        onClear={() => onChange({ genreId: undefined, page: 0 })}
      >
        {metadataLoading ? (
          <Skeleton className="h-16 w-full" />
        ) : genres.length === 0 ? (
          <p className="text-xs text-text-muted">No options</p>
        ) : (
          <div className="flex flex-wrap gap-1.5">
            {genres.map((genre) => {
              const selected = filters.genreId === genre.id
              return (
                <button
                  key={genre.id}
                  type="button"
                  aria-pressed={selected}
                  onClick={() =>
                    onChange({
                      genreId: selected ? undefined : genre.id,
                      page: 0,
                    })
                  }
                  className={cn(
                    'rounded-full border px-2.5 py-1 text-xs font-medium transition-colors',
                    selected
                      ? 'border-crimson bg-crimson text-text-inverse'
                      : 'border-border bg-surface text-text-primary hover:border-crimson/50',
                  )}
                >
                  {genre.name}
                </button>
              )
            })}
          </div>
        )}
      </FilterSection>

      <FilterSection
        title="Format"
        hasValue={filters.formatId !== undefined}
        onClear={() => onChange({ formatId: undefined, page: 0 })}
      >
        {metadataLoading ? (
          <Skeleton className="h-10 w-full" />
        ) : formats.length === 0 ? (
          <p className="text-xs text-text-muted">No options</p>
        ) : (
          <div className="flex flex-wrap gap-1.5">
            {formats.map((fmt) => {
              const selected = filters.formatId === fmt.id
              return (
                <button
                  key={fmt.id}
                  type="button"
                  aria-pressed={selected}
                  onClick={() =>
                    onChange({
                      formatId: selected ? undefined : fmt.id,
                      page: 0,
                    })
                  }
                  className={cn(
                    'rounded-full border px-2.5 py-1 text-xs font-medium transition-colors',
                    selected
                      ? 'border-crimson bg-crimson text-text-inverse'
                      : 'border-border bg-surface text-text-primary hover:border-crimson/50',
                  )}
                >
                  {fmt.code}
                </button>
              )
            })}
          </div>
        )}
      </FilterSection>

      <FilterSection
        title="Minimum Rating"
        hasValue={filters.minRating !== undefined}
        onClear={() => onChange({ minRating: undefined, page: 0 })}
      >
        <div className="flex flex-wrap gap-1.5">
          {RATING_OPTIONS.map((opt) => {
            const selected = filters.minRating === opt.value
            return (
              <button
                key={opt.label}
                type="button"
                aria-pressed={selected}
                onClick={() => onChange({ minRating: opt.value, page: 0 })}
                className={cn(
                  'rounded-full border px-2.5 py-1 text-xs font-medium transition-colors',
                  selected
                    ? 'border-crimson bg-crimson text-text-inverse'
                    : 'border-border bg-surface text-text-primary hover:border-crimson/50',
                )}
              >
                {opt.label}
              </button>
            )
          })}
        </div>
      </FilterSection>
    </div>
  )
}

export function FilterSidebar(props: FilterFacetsProps) {
  return (
    <aside
      aria-label="Movie filters"
      className="sticky top-28 w-64 shrink-0 self-start rounded-xl border border-border bg-surface p-4"
    >
      <FacetControls {...props} />
    </aside>
  )
}

export interface MobileFilterDrawerProps extends FilterFacetsProps {
  open: boolean
  onClose: () => void
  onApply: (draft: CatalogFilterState) => void
}

export function MobileFilterDrawer({
  open,
  onClose,
  onApply,
  filters,
  ...rest
}: MobileFilterDrawerProps) {
  const [draft, setDraft] = useState<CatalogFilterState>(filters)

  useEffect(() => {
    if (open) {
      Promise.resolve().then(() => setDraft(filters))
    }
  }, [open, filters])

  return (
    <Drawer open={open} onClose={onClose} title="Filter Movies" side="right">
      <div className="flex h-full flex-col justify-between gap-4">
        <FacetControls
          {...rest}
          filters={draft}
          onChange={(patch) => setDraft((prev) => ({ ...prev, ...patch }))}
          onResetAll={() =>
            setDraft((prev) => ({
              status: prev.status,
              sort: prev.sort,
              title: prev.title,
              page: 0,
            }))
          }
        />

        <div className="flex gap-2 border-t border-border pt-3">
          <Button
            variant="secondary"
            className="flex-1"
            onClick={() => {
              rest.onResetAll()
              onClose()
            }}
          >
            Reset All
          </Button>
          <Button
            className="flex-1"
            onClick={() => {
              onApply(draft)
              onClose()
            }}
          >
            Apply Filters
          </Button>
        </div>
      </div>
    </Drawer>
  )
}
