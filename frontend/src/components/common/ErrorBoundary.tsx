import { Component, type ErrorInfo, type ReactNode } from 'react'

interface ErrorBoundaryProps {
  children: ReactNode
}

interface ErrorBoundaryState {
  hasError: boolean
  message: string
}

export class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  state: ErrorBoundaryState = {
    hasError: false,
    message: '',
  }

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    return {
      hasError: true,
      message: error.message || 'An unexpected rendering error occurred.',
    }
  }

  componentDidCatch(error: Error, info: ErrorInfo): void {
    console.error('Unhandled UI error caught by ErrorBoundary:', error, info.componentStack)
  }

  private handleReset = (): void => {
    this.setState({ hasError: false, message: '' })
  }

  render(): ReactNode {
    if (this.state.hasError) {
      return (
        <main
          role="alert"
          className="flex min-h-screen items-center justify-center bg-canvas px-4 py-12"
        >
          <div className="w-full max-w-md rounded-xl border border-border bg-surface p-6 text-center shadow-sm">
            <h1 className="text-xl font-bold text-text-primary">Something went wrong</h1>
            <p className="mt-2 text-sm text-text-secondary">{this.state.message}</p>
            <div className="mt-6 flex items-center justify-center gap-3">
              <button
                type="button"
                onClick={this.handleReset}
                className="rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
              >
                Try Again
              </button>
              <a
                href="/"
                className="rounded-lg border border-border bg-surface px-4 py-2 text-sm font-semibold text-text-primary hover:bg-surface-subtle"
              >
                Go Home
              </a>
            </div>
          </div>
        </main>
      )
    }
    return this.props.children
  }
}
