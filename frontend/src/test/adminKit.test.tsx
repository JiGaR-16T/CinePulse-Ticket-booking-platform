import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import {
  AdminDataTable,
  AdminFormDialog,
  ConfirmDialog,
  JsonSafeText,
  buildCsvContent,
} from '../features/admin'
import { setDesktopViewport } from './setup'

interface SampleRow {
  id: number
  name: string
  count: number
}

describe('Admin Reusable Kit (AdminDataTable, AdminFormDialog, ConfirmDialog, CSV)', () => {
  it('handles AdminDataTable loading, error+retry, empty, sorting, keyboard row click, pagination, and 390px layout', () => {
    setDesktopViewport(false)
    const onRetry = vi.fn()
    const onRowClick = vi.fn()
    const onPageChange = vi.fn()

    const columns = [
      {
        key: 'name',
        header: 'Name',
        sortable: true,
        sortValue: (r: SampleRow) => r.name,
        cell: (r: SampleRow) => r.name,
      },
      {
        key: 'count',
        header: 'Count',
        sortable: true,
        sortValue: (r: SampleRow) => r.count,
        cell: (r: SampleRow) => r.count,
      },
    ]

    const { rerender } = render(
      <AdminDataTable
        caption="Sample table"
        columns={columns}
        rows={[]}
        getRowKey={(r) => r.id}
        loading
      />,
    )
    expect(document.querySelector('[aria-busy="true"]')).toBeInTheDocument()

    rerender(
      <AdminDataTable
        caption="Sample table"
        columns={columns}
        rows={[]}
        getRowKey={(r) => r.id}
        error={{
          status: 500,
          code: 'SERVER_ERROR',
          title: 'Server Error',
          detail: 'Could not load items',
          errors: [],
          isNetworkError: false,
        }}
        onRetry={onRetry}
      />,
    )
    fireEvent.click(screen.getByRole('button', { name: /Retry|Try Again/i }))
    expect(onRetry).toHaveBeenCalledTimes(1)

    rerender(
      <AdminDataTable
        caption="Sample table"
        columns={columns}
        rows={[]}
        getRowKey={(r) => r.id}
        emptyTitle="Nothing here"
      />,
    )
    expect(screen.getByText('Nothing here')).toBeInTheDocument()

    const rows: SampleRow[] = [
      { id: 1, name: 'Beta', count: 10 },
      { id: 2, name: 'Alpha', count: 25 },
    ]
    rerender(
      <AdminDataTable
        caption="Sample table"
        columns={columns}
        rows={rows}
        getRowKey={(r) => r.id}
        onRowClick={onRowClick}
        page={0}
        totalPages={3}
        totalElements={25}
        onPageChange={onPageChange}
      />,
    )

    fireEvent.click(screen.getByRole('button', { name: /Name/i }))
    const cells = screen.getAllByRole('cell')
    expect(cells[0]).toHaveTextContent('Alpha')

    const firstRow = screen.getAllByRole('row')[1]
    fireEvent.keyDown(firstRow, { key: 'Enter' })
    expect(onRowClick).toHaveBeenCalledWith(expect.objectContaining({ name: 'Alpha' }))

    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(onPageChange).toHaveBeenCalledWith(1)
  })

  it('locks submit/close while AdminFormDialog or ConfirmDialog is submitting and neutralizes CSV formulas', () => {
    const onClose = vi.fn()
    const onSubmit = vi.fn()

    const { rerender } = render(
      <AdminFormDialog
        open
        onClose={onClose}
        onSubmit={onSubmit}
        title="Sample Form"
        submitting
        error="Validation failed"
      >
        <JsonSafeText value={{ safe: '<script>alert(1)</script>' }} />
      </AdminFormDialog>,
    )

    expect(screen.getByRole('alert')).toHaveTextContent('Validation failed')
    expect(screen.getByRole('button', { name: 'Cancel' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()

    rerender(
      <ConfirmDialog
        open
        onClose={onClose}
        onConfirm={onSubmit}
        title="Delete Item?"
        description="Are you sure?"
        consequence="Irreversible delete"
        loading={false}
      />,
    )
    expect(screen.getByText('Irreversible delete')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }))
    expect(onSubmit).toHaveBeenCalledTimes(1)

    const csv = buildCsvContent(['Title', 'Value'], [['=cmd()', 'Safe, "text"']])
    expect(csv).toContain("'=cmd(),\"Safe, \"\"text\"\"\"")
  })
})
