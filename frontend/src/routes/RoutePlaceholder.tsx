import { Link } from 'react-router-dom'
import { Card } from '../components/ui/Card'
import { Badge } from '../components/ui/Badge'

export interface RoutePlaceholderProps {
  title: string
  routePath: string
  specSection: string
  promptNumber: 18 | 19 | 20 | 21
  description?: string
}

export function RoutePlaceholder({
  title,
  routePath,
  specSection,
  promptNumber,
  description,
}: RoutePlaceholderProps) {
  return (
    <div className="mx-auto max-w-3xl py-6">
      <Card>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <Badge variant="crimson">Prompt #{promptNumber}</Badge>
          <span className="font-mono text-xs text-text-muted">{routePath}</span>
        </div>
        <h1 className="mt-3 text-2xl font-bold text-text-primary">{title}</h1>
        <p className="mt-2 text-sm text-text-secondary">
          {description ??
            `Placeholder shell for ${title} (${specSection}). Full screen implementation arrives in Prompt #${promptNumber}.`}
        </p>
        <div className="mt-5 flex flex-wrap gap-3">
          <Link
            to="/"
            className="rounded-lg bg-crimson px-4 py-2 text-sm font-semibold text-text-inverse hover:bg-crimson-hover"
          >
            Back to Home
          </Link>
        </div>
      </Card>
    </div>
  )
}

export default RoutePlaceholder
