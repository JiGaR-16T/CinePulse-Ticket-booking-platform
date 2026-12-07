import { type ReactNode, useMemo, useState } from 'react'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Pagination } from '../../components/ui/Pagination'
import { SkeletonText } from '../../components/ui/Skeleton'
import { cn } from '../../lib/classNames'
import type { ApiError } from '../../types'

export interface AdminColumn<T> {
  key: string
  header: string
  cell: (row: T) => ReactNode
  sortable?: boolean
  sortValue?: (row: T) => string | number | boolean | null | undefined
  sticky?: boolean
  align?: 'left' | 'right' | 'center'
  className?: string
  headerClassName?: string
}

export interface AdminSortState {
  key: string
  direction: 'asc' | 'desc'
}

export interface AdminDataTableProps<T> {
  caption: string
  showCaption?: boolean
  columns: AdminColumn<T>[]
  rows: T[]
  getRowKey: (row: T) => string | number
  loading?: boolean
  error?: ApiError | null
  onRetry?: () => void
  emptyTitle?: string
  emptyDescription?: string
  emptyAction?: ReactNode
  renderActions?: (row: T) => ReactNode
  actionsHeader?: string
  onRowClick?: (row: T) => void
  page?: number
  totalPages?: number
  totalElements?: number
  onPageChange?: (nextPage: number) => void
  sortState?: AdminSortState | null
  onSortChange?: (nextSort: AdminSortState) => void
}

export function AdminDataTable<T>({
  caption,
  showCaption = false,
  columns,
  rows,
  getRowKey,
  loading = false,
  error = null,
  onRetry,
  emptyTitle = 'No records found',
  emptyDescription = 'Try adjusting your search or filter criteria.',
  emptyAction,
  renderActions,
  actionsHeader = 'Actions',
  onRowClick,
  page = 0,
  totalPages = 1,
  totalElements,
  onPageChange,
  sortState: controlledSort,
  onSortChange,
}: AdminDataTableProps<T>) {
  const [localSort, setLocalSort] = useState<AdminSortState | null>(null)
  const activeSort = controlledSort !== undefined ? controlledSort : localSort

  const displayedRows = useMemo(() => {
    if (!activeSort || onSortChange) {
      return rows
    }
    const targetCol = columns.find((c) => c.key === activeSort.key)
    if (!targetCol?.sortValue) {
      return rows
    }
    const getter = targetCol.sortValue
    const dir = activeSort.direction === 'asc' ? 1 : -1
    return [...rows].sort((a, b) => {
      const av = getter(a)
      const bv = getter(b)
      if (av === bv) return 0
      if (av === null || av === undefined) return 1
      if (bv === null || bv === undefined) return -1
      if (typeof av === 'number' && typeof bv === 'number') {
        return (av - bv) * dir
      }
      if (typeof av === 'boolean' && typeof bv === 'boolean') {
        return (Number(av) - Number(bv)) * dir
      }
      return String(av).localeCompare(String(bv)) * dir
    })
  }, [activeSort, columns, onSortChange, rows])

  const handleHeaderSort = (col: AdminColumn<T>) => {
    if (!col.sortable) return
    const nextDirection: 'asc' | 'desc' =
      activeSort?.key === col.key && activeSort.direction === 'asc' ? 'desc' : 'asc'
    const nextState: AdminSortState = { key: col.key, direction: nextDirection }
    if (onSortChange) {
      onSortChange(nextState)
    } else {
      setLocalSort(nextState)
    }
  }

  if (loading && rows.length === 0) {
    return (
      <div className="rounded-xl border border-border bg-surface p-4" aria-busy="true">
        <SkeletonText lines={5} />
      </div>
    )
  }

  if (error) {
    return <ErrorState error={error} onRetry={onRetry} />
  }

  if (rows.length === 0) {
    return <EmptyState title={emptyTitle} description={emptyDescription} action={emptyAction} />
  }

  return (
    <div className="space-y-3">
      <div className="overflow-x-auto rounded-xl border border-border bg-surface shadow-xs">
        <table className="w-full min-w-[640px] border-collapse text-left text-sm">
          <caption
            className={
              showCaption
                ? 'border-b border-border bg-canvas/60 px-4 py-2 text-left text-xs font-semibold text-text-secondary'
                : 'sr-only'
            }
          >
            {caption}
          </caption>
          <thead className="border-b border-border bg-canvas/80 text-xs font-semibold uppercase tracking-wide text-text-secondary">
            <tr>
              {columns.map((col, idx) => {
                const isSticky = col.sticky ?? idx === 0
                const isSorted = activeSort?.key === col.key
                const ariaSort = col.sortable
                  ? isSorted
                    ? activeSort.direction === 'asc'
                      ? 'ascending'
                      : 'descending'
                    : 'none'
                  : undefined
                return (
                  <th
                    key={col.key}
                    scope="col"
                    aria-sort={ariaSort}
                    className={cn(
                      'px-4 py-3 whitespace-nowrap',
                      isSticky && 'sticky left-0 z-10 bg-canvas/95 shadow-[1px_0_0_0_var(--color-border)]',
                      col.align === 'right' && 'text-right',
                      col.align === 'center' && 'text-center',
                      col.headerClassName,
                    )}
                  >
                    {col.sortable ? (
                      <button
                        type="button"
                        onClick={() => handleHeaderSort(col)}
                        className="inline-flex items-center gap-1 font-semibold text-text-secondary hover:text-text-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-crimson"
                      >
                        <span>{col.header}</span>
                        <span aria-hidden="true" className="text-[10px]">
                          {isSorted ? (activeSort.direction === 'asc' ? '▲' : '▼') : '↕'}
                        </span>
                      </button>
                    ) : (
                      col.header
                    )}
                  </th>
                )
              })}
              {renderActions && (
                <th scope="col" className="px-4 py-3 text-right whitespace-nowrap">
                  {actionsHeader}
                </th>
              )}
            </tr>
          </thead>
          <tbody className="divide-y divide-border">
            {displayedRows.map((row) => {
              const rowKey = getRowKey(row)
              return (
                <tr
                  key={rowKey}
                  tabIndex={onRowClick ? 0 : undefined}
                  onClick={onRowClick ? () => onRowClick(row) : undefined}
                  onKeyDown={
                    onRowClick
                      ? (e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault()
                            onRowClick(row)
                          }
                        }
                      : undefined
                  }
                  className={cn(
                    'transition-colors hover:bg-surface-subtle/60',
                    onRowClick && 'cursor-pointer focus-visible:bg-surface-subtle focus-visible:outline-none',
                  )}
                >
                  {columns.map((col, idx) => {
                    const isSticky = col.sticky ?? idx === 0
                    return (
                      <td
                        key={col.key}
                        className={cn(
                          'px-4 py-3 align-middle text-text-primary',
                          isSticky && 'sticky left-0 z-10 bg-surface shadow-[1px_0_0_0_var(--color-border)]',
                          col.align === 'right' && 'text-right',
                          col.align === 'center' && 'text-center',
                          col.className,
                        )}
                      >
                        {col.cell(row)}
                      </td>
                    )
                  })}
                  {renderActions && (
                    <td
                      className="px-4 py-3 text-right align-middle whitespace-nowrap"
                      onClick={(e) => e.stopPropagation()}
                    >
                      <div className="inline-flex items-center justify-end gap-2">
                        {renderActions(row)}
                      </div>
                    </td>
                  )}
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>

      {(totalElements !== undefined || totalPages > 1) && (
        <div className="flex flex-wrap items-center justify-between gap-3">
          <p className="text-xs text-text-secondary">
            {totalElements !== undefined
              ? `Showing ${displayedRows.length} of ${totalElements} record${totalElements === 1 ? '' : 's'}`
              : `Page ${page + 1} of ${Math.max(1, totalPages)}`}
          </p>
          {onPageChange && (
            <Pagination page={page} totalPages={totalPages} onPageChange={onPageChange} />
          )}
        </div>
      )}
    </div>
  )
}
