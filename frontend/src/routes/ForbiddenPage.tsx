import { Link } from 'react-router-dom'
import { Card } from '../components/ui/Card'

export function ForbiddenPage() {
  return (
    <main className="mx-auto flex min-h-[60vh] max-w-lg items-center justify-center px-4 py-12">
      <Card className="w-full text-center">
        <p className="text-sm font-semibold text-danger">403 Forbidden</p>
        <h1 className="mt-2 text-2xl font-bold text-text-primary">
          Administrator Access Required
        </h1>
        <p className="mt-2 text-sm text-text-secondary">
          Your account does not have administrator permissions to view this area.
        </p>
        <div className="mt-6 flex justify-center gap-3">
          <Link
            to="/"
            className="rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Back to Home
          </Link>
        </div>
      </Card>
    </main>
  )
}

export default ForbiddenPage
