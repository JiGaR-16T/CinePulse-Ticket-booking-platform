import { useEffect, useRef, useState } from 'react'
import { useTheme } from '../../app/theme-context'
import { cn } from '../../lib/classNames'
import { AppIcon } from './AppIcon'

export interface ThemeSelectorProps {
  compact?: boolean
  className?: string
}

export function ThemeSelector({ compact = false, className }: ThemeSelectorProps) {
  const { themeId, theme, themes, setThemeId, toggleLightDark } = useTheme()
  const [open, setOpen] = useState(false)
  const containerRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    const onPointerDown = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false)
      }
    }
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  return (
    <div ref={containerRef} className={cn('relative inline-flex items-center', className)}>
      <button
        type="button"
        onClick={() => setOpen((prev) => !prev)}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-label={`Select theme (current: ${theme.name})`}
        className={cn(
          'inline-flex items-center gap-2 rounded-xl bg-slate-hover/85 text-text-inverse transition-colors hover:bg-slate-hover',
          compact ? 'h-8 px-2 text-xs' : 'h-9 px-3 text-xs font-semibold',
        )}
      >
        <span className="flex items-center -space-x-1" aria-hidden="true">
          {theme.swatches.map((hex) => (
            <span
              key={hex}
              className="h-3 w-3 rounded-full border border-white/30"
              style={{ backgroundColor: hex }}
            />
          ))}
        </span>
        {!compact && <span className="hidden xl:inline">{theme.name}</span>}
        <AppIcon name="chevronDown" size={14} className="opacity-80" />
      </button>

      {open && (
        <div
          role="dialog"
          aria-label="Theme selector"
          className="absolute top-full right-0 z-50 mt-2 w-72 rounded-2xl border border-border bg-surface p-2 text-text-primary shadow-[var(--shadow-floating)]"
        >
          <div className="mb-1.5 flex items-center justify-between border-b border-border px-2.5 py-1.5">
            <span className="text-xs font-bold uppercase tracking-wider text-text-muted">
              Appearance ({themes.length} Themes)
            </span>
            <button
              type="button"
              onClick={toggleLightDark}
              aria-label={
                theme.polarity === 'dark' ? 'Switch to Pure Light' : 'Switch to dark theme'
              }
              className="inline-flex items-center gap-1 rounded-lg border border-border px-2 py-0.5 text-[11px] font-semibold text-text-secondary hover:bg-surface-subtle hover:text-text-primary"
            >
              <AppIcon name={theme.polarity === 'dark' ? 'sun' : 'moon'} size={12} />
              <span>{theme.polarity === 'dark' ? 'Light' : 'Dark'}</span>
            </button>
          </div>

          <ul role="listbox" aria-label="Available themes" className="max-h-80 space-y-1 overflow-y-auto pr-0.5">
            {themes.map((item) => {
              const selected = item.id === themeId
              return (
                <li key={item.id} role="option" aria-selected={selected}>
                  <button
                    type="button"
                    onClick={() => {
                      setThemeId(item.id)
                      setOpen(false)
                    }}
                    className={cn(
                      'flex w-full items-center justify-between gap-2.5 rounded-xl px-2.5 py-2 text-left transition-colors',
                      selected
                        ? 'bg-crimson-soft text-text-primary'
                        : 'text-text-primary hover:bg-surface-subtle',
                    )}
                  >
                    <div className="flex min-w-0 items-center gap-2.5">
                      <span className="flex shrink-0 items-center -space-x-1" aria-hidden="true">
                        {item.swatches.map((hex) => (
                          <span
                            key={hex}
                            className="h-3.5 w-3.5 rounded-full border border-white/25"
                            style={{ backgroundColor: hex }}
                          />
                        ))}
                      </span>
                      <div className="min-w-0">
                        <p className="truncate text-xs font-bold">{item.name}</p>
                        <p className="truncate text-[11px] text-text-muted">{item.description}</p>
                      </div>
                    </div>
                    {selected && (
                      <AppIcon name="check" size={15} className="shrink-0 text-crimson" />
                    )}
                  </button>
                </li>
              )
            })}
          </ul>
        </div>
      )}
    </div>
  )
}
