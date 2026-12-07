import { Link } from 'react-router-dom'
import { Card } from '../components/ui/Card'

export function NotFoundPage() {
  return (
    <div className="mx-auto max-w-lg py-12 text-center">
      <Card>
        <p className="text-sm font-semibold text-crimson">404</p>
        <h1 className="mt-2 text-2xl font-bold text-text-primary">Page not found</h1>
        <p className="mt-2 text-sm text-text-secondary">
          The page you are looking for does not exist or may have moved.
        </p>
        <div className="mt-6 flex justify-center gap-3">
          <Link
            to="/"
            className="rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Go Home
          </Link>
          <Link
            to="/movies"
            className="rounded-lg border border-border-strong bg-surface px-4 py-2 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
          >
            Browse Movies
          </Link>
        </div>
      </Card>
    </div>
  )
}

export default NotFoundPage
