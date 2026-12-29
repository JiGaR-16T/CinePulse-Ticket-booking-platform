import { useTheme } from '../../app/theme-context'
import { cn } from '../../lib/classNames'
import { AppIcon } from './AppIcon'

export interface ThemeSelectorProps {
  compact?: boolean
  className?: string
}

/**
 * Simple one-click switcher between CinePulse's two themes: Cinematic Dark and Pure Light.
 */
export function ThemeSelector({ compact = false, className }: ThemeSelectorProps) {
  const { themeId, setThemeId } = useTheme()
  const isLight = themeId === 'pure-light'

  if (compact) {
    return (
      <button
        type="button"
        onClick={() => setThemeId(isLight ? 'cinematic-dark' : 'pure-light')}
        aria-pressed={isLight}
        aria-label={isLight ? 'Switch to Cinematic Dark theme' : 'Switch to Pure Light theme'}
        title={isLight ? 'Cinematic Dark' : 'Pure Light'}
        className={cn(
          'inline-flex h-8 w-8 items-center justify-center rounded-xl bg-slate-hover/85 text-text-inverse transition-colors hover:bg-slate-hover',
          className,
        )}
      >
        <AppIcon name={isLight ? 'moon' : 'sun'} size={15} />
      </button>
    )
  }

  return (
    <div
      role="group"
      aria-label="Theme switcher"
      className={cn(
        'inline-flex h-9 items-center rounded-xl border border-white/10 bg-slate-hover/80 p-0.5 text-xs font-semibold',
        className,
      )}
    >
      <button
        type="button"
        onClick={() => setThemeId('cinematic-dark')}
        aria-pressed={!isLight}
        aria-label="Cinematic Dark theme"
        className={cn(
          'inline-flex h-full items-center gap-1.5 rounded-[10px] px-2.5 transition-colors',
          !isLight
            ? 'bg-crimson text-white shadow-sm'
            : 'text-text-inverse/75 hover:text-text-inverse',
        )}
      >
        <AppIcon name="moon" size={13} />
        <span className="hidden xl:inline">Dark</span>
      </button>
      <button
        type="button"
        onClick={() => setThemeId('pure-light')}
        aria-pressed={isLight}
        aria-label="Pure Light theme"
        className={cn(
          'inline-flex h-full items-center gap-1.5 rounded-[10px] px-2.5 transition-colors',
          isLight
            ? 'bg-white text-slate-900 shadow-sm'
            : 'text-text-inverse/75 hover:text-text-inverse',
        )}
      >
        <AppIcon name="sun" size={13} />
        <span className="hidden xl:inline">Light</span>
      </button>
    </div>
  )
}
