const FORMULA_PREFIX = /^[=+\-@]/

export function neutralizeCsvFormula(value: string): string {
  if (!value) return ''
  return FORMULA_PREFIX.test(value) ? `'${value}` : value
}

export function escapeCsvCell(raw: unknown): string {
  if (raw === null || raw === undefined) return ''
  const str = neutralizeCsvFormula(String(raw))
  if (/[",\r\n]/.test(str)) {
    return `"${str.replaceAll('"', '""')}"`
  }
  return str
}

export function buildCsvContent(headers: string[], rows: unknown[][]): string {
  const lines = [headers.map((h) => escapeCsvCell(h)).join(',')]
  for (const row of rows) {
    lines.push(row.map((cell) => escapeCsvCell(cell)).join(','))
  }
  return `${lines.join('\r\n')}\r\n`
}

export function triggerCsvDownload(data: Blob | string, filename: string): void {
  const blob =
    data instanceof Blob
      ? data
      : new Blob([data], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.append(anchor)
  anchor.click()
  anchor.remove()
  URL.revokeObjectURL(url)
}
