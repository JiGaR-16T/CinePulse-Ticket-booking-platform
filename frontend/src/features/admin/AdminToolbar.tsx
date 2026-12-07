import { type ReactNode, useEffect, useState } from 'react'
import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { cn } from '../../lib/classNames'

export interface AdminToolbarProps {
  search?: string
  onSearchChange?: (next: string) => void
  searchPlaceholder?: string
  searchLabel?: string
  children?: ReactNode
  onReset?: () => void
  hasActiveFilters?: boolean
  createLabel?: string
  onCreate?: () => void
  secondaryActions?: ReactNode
  className?: string
}

export function AdminToolbar({
  search,
  onSearchChange,
  searchPlaceholder = 'Search…',
  searchLabel = 'Search records',
  children,
  onReset,
  hasActiveFilters = false,
  createLabel,
  onCreate,
  secondaryActions,
  className,
}: AdminToolbarProps) {
  const [draftSearch, setDraftSearch] = useState(search ?? '')
  const [prevPropSearch, setPrevPropSearch] = useState(search)

  if (search !== prevPropSearch) {
    setPrevPropSearch(search)
    setDraftSearch(search ?? '')
  }

  useEffect(() => {
    if (!onSearchChange) return
    if (draftSearch === (search ?? '')) return
    const timer = window.setTimeout(() => {
      onSearchChange(draftSearch)
    }, 250)
    return () => window.clearTimeout(timer)
  }, [draftSearch, onSearchChange, search])

  return (
    <div
      className={cn(
        'flex flex-col gap-3 rounded-xl border border-border bg-surface p-4 sm:flex-row sm:flex-wrap sm:items-end sm:justify-between',
        className,
      )}
    >
      <div className="flex flex-1 flex-wrap items-end gap-3">
        {onSearchChange && (
          <div className="w-full min-w-[200px] sm:w-64">
            <label htmlFor="admin-toolbar-search" className="mb-1 block text-xs font-semibold text-text-secondary">
              {searchLabel}
            </label>
            <Input
              id="admin-toolbar-search"
              type="search"
              value={draftSearch}
              onChange={(e) => setDraftSearch(e.target.value)}
              placeholder={searchPlaceholder}
            />
          </div>
        )}
        {children}
        {onReset && hasActiveFilters && (
          <Button variant="ghost" size="sm" onClick={onReset}>
            Clear filters
          </Button>
        )}
      </div>

      {(secondaryActions || (onCreate && createLabel)) && (
        <div className="flex flex-wrap items-center gap-2">
          {secondaryActions}
          {onCreate && createLabel && (
            <Button variant="primary" size="md" onClick={onCreate}>
              {createLabel}
            </Button>
          )}
        </div>
      )}
    </div>
  )
}
