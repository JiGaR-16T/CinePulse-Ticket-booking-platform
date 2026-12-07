import { Link, Outlet } from 'react-router-dom'

export function AuthLayout() {
  return (
    <div className="flex min-h-screen flex-col bg-canvas text-text-primary">
      <header className="safe-top bg-slate-header text-text-inverse">
        <div className="mx-auto flex h-14 max-w-5xl items-center justify-between px-4">
          <Link to="/" className="text-lg font-extrabold tracking-tight text-text-inverse">
            CinePulse
          </Link>
          <Link to="/" className="text-xs font-medium text-text-inverse/80 hover:text-text-inverse">
            Back to Home
          </Link>
        </div>
      </header>

      <main id="main-content" className="flex flex-1 items-center justify-center px-4 py-10">
        <div className="w-full max-w-md">
          <Outlet />
        </div>
      </main>
    </div>
  )
}
