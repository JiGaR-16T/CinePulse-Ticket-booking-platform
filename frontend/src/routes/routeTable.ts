export type RouteAccess = 'public' | 'customer' | 'admin'
export type RouteLayoutKind = 'customer' | 'auth' | 'admin'

export interface RouteEntry {
  path: string
  title: string
  specSection: string
  promptNumber: 18 | 19 | 20 | 21
  access: RouteAccess
  layout: RouteLayoutKind
}

export const CUSTOMER_ROUTE_TABLE: readonly RouteEntry[] = [
  { path: '/', title: 'Home', specSection: 'Section 4.1', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/login', title: 'Customer Login', specSection: 'Section 4.3', promptNumber: 18, access: 'public', layout: 'auth' },
  { path: '/register', title: 'Customer Registration', specSection: 'Section 4.4', promptNumber: 18, access: 'public', layout: 'auth' },
  { path: '/forgot-password', title: 'Forgot Password', specSection: 'Section 4.5', promptNumber: 18, access: 'public', layout: 'auth' },
  { path: '/reset-password', title: 'Reset Password', specSection: 'Section 4.5', promptNumber: 18, access: 'public', layout: 'auth' },
  { path: '/movies', title: 'Movie Catalog & Search', specSection: 'Section 4.6-4.8', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/movies/:id', title: 'Movie Details & Reviews', specSection: 'Section 4.9', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/movies/:id/showtimes', title: 'Showtime Selection', specSection: 'Section 4.11-4.12', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/cinemas', title: 'Theatre Listings', specSection: 'Section 4.10', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/cinemas/:theaterId/shows', title: 'Cinema Showtimes', specSection: 'Section 4.10', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/shows/:showId/seats', title: 'Seat Layout Selection', specSection: 'Section 4.13', promptNumber: 18, access: 'public', layout: 'customer' },
  { path: '/grab-a-bite/:bookingId', title: 'Grab a Bite', specSection: 'Add-On Feature 1', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/checkout/:bookingId', title: 'Booking Summary & Coupons', specSection: 'Section 4.14-4.15', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/payment/:bookingId', title: 'Simulated Payment', specSection: 'Section 4.16', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/bookings', title: 'Booking History', specSection: 'Section 4.19', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/bookings/:bookingId', title: 'Booking Details & Refund Ledger', specSection: 'Section 4.20-4.21', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/bookings/:bookingId/confirmation', title: 'Booking Confirmation', specSection: 'Section 4.17', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/bookings/:bookingId/ticket', title: 'Digital M-Ticket & Pickup Pass', specSection: 'Section 4.18', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/profile', title: 'Profile & Account Settings', specSection: 'Section 4.22', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/offers', title: 'Offers Directory', specSection: 'Section 4.23', promptNumber: 19, access: 'public', layout: 'customer' },
  { path: '/events', title: 'Events & Live Entertainment', specSection: 'Extended Feature O', promptNumber: 19, access: 'public', layout: 'customer' },
  { path: '/notifications', title: 'In-App Notifications', specSection: 'Section 4.24', promptNumber: 19, access: 'customer', layout: 'customer' },
  { path: '/help', title: 'Help & Support', specSection: 'Section 4.24', promptNumber: 19, access: 'public', layout: 'customer' },
] as const

export const ADMIN_ROUTE_TABLE: readonly RouteEntry[] = [
  { path: '/admin/login', title: 'Admin Login', specSection: 'Section 5.1', promptNumber: 20, access: 'public', layout: 'auth' },
  { path: '/admin/dashboard', title: 'Admin Dashboard', specSection: 'Section 5.2', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/users', title: 'User Management', specSection: 'Section 5.3', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/cities', title: 'City Management', specSection: 'Section 5.4', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/metadata', title: 'Genre, Language & Format Management', specSection: 'Section 5.5', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/movies', title: 'Movie Management', specSection: 'Section 5.6', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/theaters', title: 'Theatre Management', specSection: 'Section 5.7', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/screens', title: 'Screen Management', specSection: 'Section 5.8', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/seats', title: 'Bulk Seat & Category Management', specSection: 'Section 5.9', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/shows', title: 'Show Scheduling & Pricing', specSection: 'Section 5.10', promptNumber: 20, access: 'admin', layout: 'admin' },
  { path: '/admin/bookings', title: 'Booking Management', specSection: 'Section 5.11', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/payments', title: 'Payment Records', specSection: 'Section 5.12', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/refunds', title: 'Refund Records', specSection: 'Section 5.13', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/tickets/validate', title: 'Digital Ticket Scanner & Desk Verify', specSection: 'Section 5.14', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/kitchen', title: 'Kitchen & Interval Delivery', specSection: 'Add-On Feature 6', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/coupons', title: 'Coupon Management', specSection: 'Section 5.15', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/reviews', title: 'Review Moderation', specSection: 'Section 5.16', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/audit-logs', title: 'Audit Logs', specSection: 'Section 5.17', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/reports', title: 'Reports & Analytics', specSection: 'Section 5.18', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/notifications', title: 'Notification & WhatsApp Monitor', specSection: 'Section 5.19', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/events', title: 'Events Management', specSection: 'Admin Module 10', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/support', title: 'Support Tickets', specSection: 'Admin Module 17', promptNumber: 21, access: 'admin', layout: 'admin' },
  { path: '/admin/settings', title: 'System Settings', specSection: 'Admin Module 16', promptNumber: 21, access: 'admin', layout: 'admin' },
] as const

export const ALL_ROUTE_ENTRIES: readonly RouteEntry[] = [
  ...CUSTOMER_ROUTE_TABLE,
  ...ADMIN_ROUTE_TABLE,
]
