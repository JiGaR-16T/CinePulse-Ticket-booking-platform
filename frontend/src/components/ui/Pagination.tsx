import { cn } from '../../lib/classNames'

export interface PaginationProps {
  page: number
  totalPages: number
  totalElements?: number
  onPageChange: (page: number) => void
  className?: string
}

export function Pagination({
  page,
  totalPages,
  totalElements,
  onPageChange,
  className,
}: PaginationProps) {
  if (totalPages <= 1) {
    return null
  }

  const maxVisible = 5
  const start = Math.max(0, Math.min(page - Math.floor(maxVisible / 2), totalPages - maxVisible))
  const end = Math.min(totalPages, start + maxVisible)
  const pages: number[] = []
  for (let p = start; p < end; p += 1) {
    pages.push(p)
  }

  return (
    <nav
      aria-label="Pagination"
      className={cn('flex flex-wrap items-center justify-between gap-3', className)}
    >
      <p className="text-xs text-text-secondary">
        Page {page + 1} of {totalPages}
        {totalElements !== undefined ? ` (${totalElements} items)` : ''}
      </p>

      <div className="flex items-center gap-1">
        <button
          type="button"
          disabled={page <= 0}
          onClick={() => onPageChange(page - 1)}
          aria-label="Previous page"
          className="rounded-lg border border-border bg-surface px-3 py-1.5 text-xs font-medium text-text-primary hover:bg-surface-subtle disabled:cursor-not-allowed disabled:opacity-50"
        >
          Previous
        </button>

        {pages.map((p) => {
          const isCurrent = p === page
          return (
            <button
              key={p}
              type="button"
              onClick={() => onPageChange(p)}
              aria-label={`Page ${p + 1}`}
              aria-current={isCurrent ? 'page' : undefined}
              className={cn(
                'min-w-8 rounded-lg border px-2.5 py-1.5 text-xs font-semibold transition-colors',
                isCurrent
                  ? 'border-crimson bg-crimson text-text-inverse'
                  : 'border-border bg-surface text-text-primary hover:bg-surface-subtle',
              )}
            >
              {p + 1}
            </button>
          )
        })}

        <button
          type="button"
          disabled={page >= totalPages - 1}
          onClick={() => onPageChange(page + 1)}
          aria-label="Next page"
          className="rounded-lg border border-border bg-surface px-3 py-1.5 text-xs font-medium text-text-primary hover:bg-surface-subtle disabled:cursor-not-allowed disabled:opacity-50"
        >
          Next
        </button>
      </div>
    </nav>
  )
}
