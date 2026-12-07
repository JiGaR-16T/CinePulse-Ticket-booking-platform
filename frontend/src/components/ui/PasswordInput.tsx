import { type InputHTMLAttributes, useState } from 'react'
import { cn } from '../../lib/classNames'

export interface PasswordInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  invalid?: boolean
}

export function PasswordInput({ className, disabled, invalid, ...rest }: PasswordInputProps) {
  const [visible, setVisible] = useState(false)

  return (
    <div className="relative flex w-full items-center">
      <input
        type={visible ? 'text' : 'password'}
        disabled={disabled}
        aria-invalid={invalid ? true : rest['aria-invalid']}
        className={cn(
          'block w-full rounded-lg border border-border-strong bg-surface py-2 pr-16 pl-3 text-sm text-text-primary placeholder:text-text-muted',
          'aria-[invalid=true]:border-danger disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:opacity-70',
          className,
        )}
        {...rest}
      />
      <button
        type="button"
        disabled={disabled}
        aria-pressed={visible}
        aria-label={visible ? 'Hide password' : 'Show password'}
        onClick={() => setVisible((prev) => !prev)}
        className="absolute right-2 rounded px-2 py-1 text-xs font-medium text-text-secondary hover:bg-surface-subtle hover:text-text-primary"
      >
        {visible ? 'Hide' : 'Show'}
      </button>
    </div>
  )
}
