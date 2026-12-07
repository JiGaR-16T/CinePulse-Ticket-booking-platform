import type { PaymentMethod, TicketDeliveryMode } from '../types'

export interface CheckoutIntentDraft {
  deliveryMode: TicketDeliveryMode
  couponCode: string | null
  paymentMethod: PaymentMethod
  discountAmount?: number
  previewTotal?: number
}

const draftStore = new Map<number, CheckoutIntentDraft>()

export function saveCheckoutDraft(bookingId: number, draft: CheckoutIntentDraft): void {
  draftStore.set(bookingId, { ...draft })
}

export function getCheckoutDraft(bookingId: number): CheckoutIntentDraft | null {
  return draftStore.get(bookingId) ?? null
}

export function clearCheckoutDraft(bookingId: number): void {
  draftStore.delete(bookingId)
}
