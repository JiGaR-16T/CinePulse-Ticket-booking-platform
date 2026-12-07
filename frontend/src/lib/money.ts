const inrFormatter = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
})

export function formatInr(amount: number | string | null | undefined): string {
  if (amount === null || amount === undefined || amount === '') {
    return inrFormatter.format(0)
  }
  const numeric = typeof amount === 'string' ? Number(amount) : amount
  if (!Number.isFinite(numeric)) {
    return inrFormatter.format(0)
  }
  return inrFormatter.format(numeric)
}
