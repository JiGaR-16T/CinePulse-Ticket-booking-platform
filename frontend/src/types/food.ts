export type FoodOrderType = 'PICKUP' | 'INTERVAL_SEAT_DELIVERY'

export type FoodOrderStatus =
  | 'PENDING_PAYMENT'
  | 'ORDER_RECEIVED'
  | 'PREPARING'
  | 'OUT_FOR_DELIVERY'
  | 'DELIVERED'
  | 'CANCELLED'
  | 'FAILED'

export interface FoodCategoryDto {
  id: number
  name: string
  displayOrder: number
  active: boolean
}

export interface FoodItemDto {
  id: number
  categoryId: number
  categoryName: string
  name: string
  description: string | null
  portionLabel: string | null
  price: number
  imageUrl: string | null
  veg: boolean
  available: boolean
  active: boolean
  maxQtyPerOrder: number
}

export interface FoodComboDto {
  id: number
  categoryId: number
  categoryName: string
  name: string
  description: string | null
  price: number
  imageUrl: string | null
  veg: boolean
  available: boolean
  active: boolean
  maxQtyPerOrder: number
  includedItems: string[]
}

export interface FoodMenuResponse {
  categories: FoodCategoryDto[]
  items: FoodItemDto[]
  combos: FoodComboDto[]
}

export interface FoodOrderSelectionItem {
  foodItemId?: number | null
  foodComboId?: number | null
  quantity: number
}

export interface UpsertBookingFoodOrderRequest {
  orderType: FoodOrderType
  deliverySeatId?: number | null
  items: FoodOrderSelectionItem[]
}

export interface BookingFoodOrderItemDto {
  id: number
  foodItemId: number | null
  foodComboId: number | null
  itemName: string
  unitPrice: number
  quantity: number
  lineTotal: number
}

export interface FoodOrderStatusHistoryDto {
  oldStatus: string | null
  newStatus: string
  note: string | null
  changedAt: string
}

export interface BookingFoodOrderDto {
  id: number
  bookingId: number
  bookingReference: string
  movieTitle: string
  theaterName: string
  screenName: string
  showStartAt: string
  orderType: FoodOrderType
  deliverySeatId: number | null
  deliverySeatLabel: string | null
  foodSubtotal: number
  deliveryFee: number
  foodTotal: number
  status: FoodOrderStatus
  scheduledDeliveryAt: string | null
  cutoffAt: string | null
  refundedAmount: number
  items: BookingFoodOrderItemDto[]
  history: FoodOrderStatusHistoryDto[]
}

export interface AdvanceFoodOrderStatusRequest {
  newStatus: FoodOrderStatus
  note?: string | null
}

export interface UpsertFoodItemRequest {
  categoryId: number
  name: string
  description?: string | null
  portionLabel?: string | null
  price: number
  imageUrl?: string | null
  veg: boolean
  available: boolean
  active: boolean
  maxQtyPerOrder: number
}
