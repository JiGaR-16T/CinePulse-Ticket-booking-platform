import { lazy, Suspense } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { Card } from '../components/ui/Card'
import { SkeletonText } from '../components/ui/Skeleton'
import { AdminLayout } from '../layouts/AdminLayout'
import { AuthLayout } from '../layouts/AuthLayout'
import { CustomerLayout } from '../layouts/CustomerLayout'
import { AdminProtectedRoute, ProtectedRoute } from './Guards'
import { ADMIN_ROUTE_TABLE, CUSTOMER_ROUTE_TABLE, type RouteEntry } from './routeTable'

const LazyNotFoundPage = lazy(() => import('./NotFoundPage'))

const LazyHomePage = lazy(() => import('../pages/customer/HomePage'))
const LazyLoginPage = lazy(() => import('../pages/customer/LoginPage'))
const LazyRegisterPage = lazy(() => import('../pages/customer/RegisterPage'))
const LazyForgotPasswordPage = lazy(() => import('../pages/customer/ForgotPasswordPage'))
const LazyMoviesCatalogPage = lazy(() => import('../pages/customer/MoviesCatalogPage'))
const LazyMovieDetailPage = lazy(() => import('../pages/customer/MovieDetailPage'))
const LazyCinemasPage = lazy(() => import('../pages/customer/CinemasPage'))
const LazyCinemaShowsPage = lazy(() => import('../pages/customer/CinemaShowsPage'))
const LazyShowtimesPage = lazy(() => import('../pages/customer/ShowtimesPage'))
const LazySeatLayoutPage = lazy(() => import('../pages/customer/SeatLayoutPage'))
const LazyGrabABitePage = lazy(() => import('../pages/customer/GrabABitePage'))
const LazyCheckoutPage = lazy(() => import('../pages/customer/CheckoutPage'))
const LazyPaymentPage = lazy(() => import('../pages/customer/PaymentPage'))
const LazyBookingConfirmationPage = lazy(
  () => import('../pages/customer/BookingConfirmationPage'),
)
const LazyTicketPage = lazy(() => import('../pages/customer/TicketPage'))
const LazyBookingsHistoryPage = lazy(
  () => import('../pages/customer/BookingsHistoryPage'),
)
const LazyBookingDetailPage = lazy(
  () => import('../pages/customer/BookingDetailPage'),
)
const LazyProfilePage = lazy(() => import('../pages/customer/ProfilePage'))
const LazyOffersPage = lazy(() => import('../pages/customer/OffersPage'))
const LazyEventsPage = lazy(() => import('../pages/customer/EventsPage'))
const LazyNotificationsPage = lazy(
  () => import('../pages/customer/NotificationsPage'),
)
const LazyHelpPage = lazy(() => import('../pages/customer/HelpPage'))

const LazyAdminLoginPage = lazy(() => import('../pages/admin/AdminLoginPage'))
const LazyAdminDashboardPage = lazy(() => import('../pages/admin/AdminDashboardPage'))
const LazyAdminUsersPage = lazy(() => import('../pages/admin/AdminUsersPage'))
const LazyAdminCitiesPage = lazy(() => import('../pages/admin/AdminCitiesPage'))
const LazyAdminMetadataPage = lazy(() => import('../pages/admin/AdminMetadataPage'))
const LazyAdminMoviesPage = lazy(() => import('../pages/admin/AdminMoviesPage'))
const LazyAdminTheatersPage = lazy(() => import('../pages/admin/AdminTheatersPage'))
const LazyAdminScreensPage = lazy(() => import('../pages/admin/AdminScreensPage'))
const LazyAdminSeatsPage = lazy(() => import('../pages/admin/AdminSeatsPage'))
const LazyAdminShowsPage = lazy(() => import('../pages/admin/AdminShowsPage'))
const LazyAdminBookingsPage = lazy(() => import('../pages/admin/AdminBookingsPage'))
const LazyAdminPaymentsPage = lazy(() => import('../pages/admin/AdminPaymentsPage'))
const LazyAdminRefundsPage = lazy(() => import('../pages/admin/AdminRefundsPage'))
const LazyAdminTicketScannerPage = lazy(
  () => import('../pages/admin/AdminTicketScannerPage'),
)
const LazyAdminKitchenPage = lazy(() => import('../pages/admin/AdminKitchenPage'))
const LazyAdminCouponsPage = lazy(() => import('../pages/admin/AdminCouponsPage'))
const LazyAdminReviewsPage = lazy(() => import('../pages/admin/AdminReviewsPage'))
const LazyAdminAuditLogsPage = lazy(() => import('../pages/admin/AdminAuditLogsPage'))
const LazyAdminReportsPage = lazy(() => import('../pages/admin/AdminReportsPage'))
const LazyAdminNotificationsPage = lazy(
  () => import('../pages/admin/AdminNotificationsPage'),
)
const LazyAdminEventsPage = lazy(() => import('../pages/admin/AdminEventsPage'))
const LazyAdminSupportPage = lazy(() => import('../pages/admin/AdminSupportPage'))
const LazyAdminSettingsPage = lazy(() => import('../pages/admin/AdminSettingsPage'))

function PageSuspenseFallback() {
  return (
    <div className="mx-auto max-w-3xl py-6" aria-busy="true">
      <Card>
        <SkeletonText lines={4} />
      </Card>
    </div>
  )
}

function renderCustomerEntry(entry: RouteEntry) {
  let content: React.ReactNode
  switch (entry.path) {
    case '/':
      content = <LazyHomePage />
      break
    case '/login':
      content = <LazyLoginPage />
      break
    case '/register':
      content = <LazyRegisterPage />
      break
    case '/forgot-password':
    case '/reset-password':
      content = <LazyForgotPasswordPage />
      break
    case '/movies':
      content = <LazyMoviesCatalogPage />
      break
    case '/movies/:id':
      content = <LazyMovieDetailPage />
      break
    case '/movies/:id/showtimes':
      content = <LazyShowtimesPage />
      break
    case '/cinemas':
      content = <LazyCinemasPage />
      break
    case '/cinemas/:theaterId/shows':
      content = <LazyCinemaShowsPage />
      break
    case '/shows/:showId/seats':
      content = <LazySeatLayoutPage />
      break
    case '/grab-a-bite/:bookingId':
      content = <LazyGrabABitePage />
      break
    case '/checkout/:bookingId':
      content = <LazyCheckoutPage />
      break
    case '/payment/:bookingId':
      content = <LazyPaymentPage />
      break
    case '/bookings':
      content = <LazyBookingsHistoryPage />
      break
    case '/bookings/:bookingId':
      content = <LazyBookingDetailPage />
      break
    case '/bookings/:bookingId/confirmation':
      content = <LazyBookingConfirmationPage />
      break
    case '/bookings/:bookingId/ticket':
      content = <LazyTicketPage />
      break
    case '/profile':
      content = <LazyProfilePage />
      break
    case '/offers':
      content = <LazyOffersPage />
      break
    case '/events':
      content = <LazyEventsPage />
      break
    case '/notifications':
      content = <LazyNotificationsPage />
      break
    case '/help':
      content = <LazyHelpPage />
      break
    default:
      content = <LazyNotFoundPage />
      break
  }

  return <Suspense fallback={<PageSuspenseFallback />}>{content}</Suspense>
}

function renderAdminEntry(entry: RouteEntry) {
  let content: React.ReactNode
  switch (entry.path) {
    case '/admin/login':
      content = <LazyAdminLoginPage />
      break
    case '/admin/dashboard':
      content = <LazyAdminDashboardPage />
      break
    case '/admin/users':
      content = <LazyAdminUsersPage />
      break
    case '/admin/cities':
      content = <LazyAdminCitiesPage />
      break
    case '/admin/metadata':
      content = <LazyAdminMetadataPage />
      break
    case '/admin/movies':
      content = <LazyAdminMoviesPage />
      break
    case '/admin/theaters':
      content = <LazyAdminTheatersPage />
      break
    case '/admin/screens':
      content = <LazyAdminScreensPage />
      break
    case '/admin/seats':
      content = <LazyAdminSeatsPage />
      break
    case '/admin/shows':
      content = <LazyAdminShowsPage />
      break
    case '/admin/bookings':
      content = <LazyAdminBookingsPage />
      break
    case '/admin/payments':
      content = <LazyAdminPaymentsPage />
      break
    case '/admin/refunds':
      content = <LazyAdminRefundsPage />
      break
    case '/admin/tickets/validate':
      content = <LazyAdminTicketScannerPage />
      break
    case '/admin/kitchen':
      content = <LazyAdminKitchenPage />
      break
    case '/admin/coupons':
      content = <LazyAdminCouponsPage />
      break
    case '/admin/reviews':
      content = <LazyAdminReviewsPage />
      break
    case '/admin/audit-logs':
      content = <LazyAdminAuditLogsPage />
      break
    case '/admin/reports':
      content = <LazyAdminReportsPage />
      break
    case '/admin/notifications':
      content = <LazyAdminNotificationsPage />
      break
    case '/admin/events':
      content = <LazyAdminEventsPage />
      break
    case '/admin/support':
      content = <LazyAdminSupportPage />
      break
    case '/admin/settings':
      content = <LazyAdminSettingsPage />
      break
    default:
      content = <LazyNotFoundPage />
      break
  }

  return <Suspense fallback={<PageSuspenseFallback />}>{content}</Suspense>
}

export function AppRouter() {
  const publicCustomerRoutes = CUSTOMER_ROUTE_TABLE.filter(
    (r) => r.layout === 'customer' && r.access === 'public',
  )
  const protectedCustomerRoutes = CUSTOMER_ROUTE_TABLE.filter(
    (r) => r.layout === 'customer' && r.access === 'customer',
  )
  const customerAuthRoutes = CUSTOMER_ROUTE_TABLE.filter((r) => r.layout === 'auth')
  const adminLoginRoute = ADMIN_ROUTE_TABLE.find((r) => r.path === '/admin/login')
  const protectedAdminRoutes = ADMIN_ROUTE_TABLE.filter((r) => r.access === 'admin')

  return (
    <Routes>
      <Route element={<AuthLayout />}>
        {customerAuthRoutes.map((entry) => (
          <Route
            key={entry.path}
            path={entry.path}
            element={renderCustomerEntry(entry)}
          />
        ))}
        {adminLoginRoute && (
          <Route
            path={adminLoginRoute.path}
            element={renderAdminEntry(adminLoginRoute)}
          />
        )}
      </Route>

      <Route element={<CustomerLayout />}>
        {publicCustomerRoutes.map((entry) => (
          <Route
            key={entry.path}
            path={entry.path}
            element={renderCustomerEntry(entry)}
          />
        ))}
        <Route element={<ProtectedRoute />}>
          {protectedCustomerRoutes.map((entry) => (
            <Route
              key={entry.path}
              path={entry.path}
              element={renderCustomerEntry(entry)}
            />
          ))}
        </Route>
        <Route
          path="*"
          element={
            <Suspense fallback={<PageSuspenseFallback />}>
              <LazyNotFoundPage />
            </Suspense>
          }
        />
      </Route>

      <Route element={<AdminProtectedRoute />}>
        <Route path="/admin" element={<AdminLayout />}>
          <Route index element={<Navigate to="/admin/dashboard" replace />} />
          {protectedAdminRoutes.map((entry) => (
            <Route
              key={entry.path}
              path={entry.path.replace(/^\/admin\//, '')}
              element={renderAdminEntry(entry)}
            />
          ))}
        </Route>
      </Route>
    </Routes>
  )
}
