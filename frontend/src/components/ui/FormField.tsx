import { cloneElement, isValidElement, type ReactElement, type ReactNode, useId } from 'react'
import { cn } from '../../lib/classNames'

export interface FormFieldControlProps {
  id: string
  'aria-describedby'?: string
  'aria-invalid'?: boolean
}

export interface FormFieldProps {
  label: string
  htmlFor?: string
  hint?: string
  error?: string
  required?: boolean
  className?: string
  children: ReactNode | ((controlProps: FormFieldControlProps) => ReactNode)
}

export function FormField({
  label,
  htmlFor,
  hint,
  error,
  required = false,
  className,
  children,
}: FormFieldProps) {
  const autoId = useId()
  const fieldId = htmlFor ?? autoId
  const hintId = hint ? `${fieldId}-hint` : undefined
  const errorId = error ? `${fieldId}-error` : undefined
  const describedBy = [hintId, errorId].filter(Boolean).join(' ') || undefined

  const controlProps: FormFieldControlProps = {
    id: fieldId,
    ...(describedBy ? { 'aria-describedby': describedBy } : {}),
    ...(error ? { 'aria-invalid': true } : {}),
  }

  let renderedChild: ReactNode
  if (typeof children === 'function') {
    renderedChild = children(controlProps)
  } else if (isValidElement(children)) {
    const childElement = children as ReactElement<Record<string, unknown>>
    const existingDescribedBy =
      typeof childElement.props['aria-describedby'] === 'string'
        ? childElement.props['aria-describedby']
        : undefined
    const mergedDescribedBy =
      [existingDescribedBy, describedBy].filter(Boolean).join(' ') || undefined

    renderedChild = cloneElement(childElement, {
      id: (childElement.props.id as string | undefined) ?? fieldId,
      ...(mergedDescribedBy ? { 'aria-describedby': mergedDescribedBy } : {}),
      ...(error ? { 'aria-invalid': true } : {}),
    })
  } else {
    renderedChild = children
  }

  return (
    <div className={cn('space-y-1.5', className)}>
      <label htmlFor={fieldId} className="block text-sm font-medium text-text-primary">
        {label}
        {required && (
          <span aria-hidden="true" className="ml-0.5 text-crimson">
            *
          </span>
        )}
      </label>

      {renderedChild}

      {hint && (
        <p id={hintId} className="text-xs text-text-secondary">
          {hint}
        </p>
      )}

      {error && (
        <p id={errorId} role="alert" className="text-xs font-medium text-danger">
          {error}
        </p>
      )}
    </div>
  )
}
