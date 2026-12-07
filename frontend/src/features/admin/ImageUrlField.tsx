import { useId, useState } from 'react'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { validateOptionalHttpUrl } from './validation'

export interface ImageUrlFieldProps {
  label: string
  value: string
  onChange: (value: string) => void
  error?: string
  hint?: string
  placeholder?: string
  previewTitle?: string
}

export function ImageUrlField({
  label,
  value,
  onChange,
  error,
  hint = 'Optional http:// or https:// image URL',
  placeholder = 'https://...',
  previewTitle = 'Image preview',
}: ImageUrlFieldProps) {
  const inputId = useId()
  const [failedUrl, setFailedUrl] = useState<string | null>(null)
  const cleanUrl = value.trim()
  const urlValidationError = validateOptionalHttpUrl(cleanUrl)
  const canRenderImg = Boolean(cleanUrl) && !urlValidationError && failedUrl !== cleanUrl

  return (
    <div className="flex items-start gap-3">
      <div className="min-w-0 flex-1">
        <FormField label={label} htmlFor={inputId} error={error} hint={hint}>
          <Input
            id={inputId}
            type="url"
            value={value}
            onChange={(e) => onChange(e.target.value)}
            placeholder={placeholder}
            invalid={Boolean(error)}
          />
        </FormField>
      </div>

      <div className="mt-6 flex h-14 w-12 shrink-0 items-center justify-center overflow-hidden rounded-lg border border-border bg-canvas text-[10px] font-medium text-text-muted">
        {canRenderImg ? (
          <img
            src={cleanUrl}
            alt={previewTitle}
            onError={() => setFailedUrl(cleanUrl)}
            className="h-full w-full object-cover"
          />
        ) : (
          <span className="px-1 text-center leading-tight">
            {cleanUrl ? 'No img' : 'Preview'}
          </span>
        )}
      </div>
    </div>
  )
}
