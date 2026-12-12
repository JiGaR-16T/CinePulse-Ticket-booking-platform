import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  changeMyPassword,
  getMyLoyalty,
  getMyPreferences,
  getMyProfile,
  getMyWatchlist,
  removeFromMyWatchlist,
  updateMyPreferences,
  updateMyProfile,
  type WatchlistItemDto,
} from '../../api'
import { useAuth } from '../../app/auth-context'
import { useTheme } from '../../app/theme-context'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { PushNotificationSettingsCard } from '../../components/common/PushNotificationSettingsCard'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Checkbox, Radio, Toggle } from '../../components/ui/CheckboxRadioToggle'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { PasswordInput } from '../../components/ui/PasswordInput'
import { Skeleton } from '../../components/ui/Skeleton'
import {
  validateName,
  validateOptionalPhone,
  validatePasswordPolicy,
} from '../../features/auth/authValidation'
import { useAsync } from '../../hooks/useAsync'
import { cn } from '../../lib/classNames'
import { formatUtcInstant } from '../../lib/date'
import { isApiError, normalizeApiError } from '../../lib/errors'
import { useWatchlist } from '../../lib/watchlist'
import type { LoyaltySummaryDto } from '../../types'
import type { TicketDeliveryMode, UserProfileDto } from '../../types'

const E164_WHATSAPP_REGEX = /^\+[1-9]\d{9,14}$/

export function ProfilePage() {
  const { logout } = useAuth()
  const { showToast } = useToast()

  const loadProfile = useCallback(() => getMyProfile(), [])
  const {
    data: profile,
    error,
    loading,
    refetch,
  } = useAsync<UserProfileDto>(loadProfile, [])

  if (loading && !profile) {
    return (
      <div className="mx-auto max-w-3xl space-y-5" aria-busy="true">
        <Skeleton className="h-28 rounded-2xl" />
        <Skeleton className="h-80 rounded-2xl" />
      </div>
    )
  }

  if (error && !profile) {
    return (
      <ErrorState
        title="Unable to load profile"
        error={error}
        onRetry={refetch}
      />
    )
  }

  if (!profile) return null

  return (
    <ProfileLoadedView
      key={`${profile.userId}-${profile.name}-${profile.whatsappOptIn}-${profile.ticketMode}-${profile.fbPreference}`}
      profile={profile}
      onProfileUpdated={refetch}
      onLogout={logout}
      showToast={showToast}
    />
  )
}

function ProfileLoadedView({
  profile,
  onProfileUpdated,
  onLogout,
  showToast,
}: {
  profile: UserProfileDto
  onProfileUpdated: () => void
  onLogout: (allSessions?: boolean) => Promise<void>
  showToast: ReturnType<typeof useToast>['showToast']
}) {
  const [name, setName] = useState(profile.name)
  const [phone, setPhone] = useState(profile.phone ?? '')
  const [whatsappNumber, setWhatsappNumber] = useState('')
  const [whatsappOptIn, setWhatsappOptIn] = useState(profile.whatsappOptIn)
  const [ticketMode, setTicketMode] = useState<TicketDeliveryMode>(profile.ticketMode)
  const [fbPreference, setFbPreference] = useState(profile.fbPreference)
  const [profileErrors, setProfileErrors] = useState<Record<string, string>>({})
  const [savingProfile, setSavingProfile] = useState(false)

  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [passwordErrors, setPasswordErrors] = useState<Record<string, string>>({})
  const [updatingPassword, setUpdatingPassword] = useState(false)

  const initials = profile.name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0]?.toUpperCase() ?? '')
    .join('')

  const handleSaveProfile = async (e: FormEvent) => {
    e.preventDefault()
    const nextErrs: Record<string, string> = {}

    const nameErr = validateName(name)
    if (nameErr) nextErrs.name = nameErr

    const phoneErr = validateOptionalPhone(phone)
    if (phoneErr) nextErrs.phone = phoneErr

    const cleanWa = whatsappNumber.trim()
    if (whatsappOptIn) {
      if (cleanWa && !E164_WHATSAPP_REGEX.test(cleanWa)) {
        nextErrs.whatsappNumber = 'Invalid E.164 WhatsApp number format (e.g. +919876543210)'
      } else if (!cleanWa && !profile.whatsappNumber) {
        nextErrs.whatsappNumber =
          'Enter a valid E.164 WhatsApp number (e.g. +919876543210) to opt in'
      }
    } else if (cleanWa && !E164_WHATSAPP_REGEX.test(cleanWa)) {
      nextErrs.whatsappNumber = 'Invalid E.164 WhatsApp number format (e.g. +919876543210)'
    }

    if (Object.keys(nextErrs).length > 0) {
      setProfileErrors(nextErrs)
      return
    }

    setProfileErrors({})
    setSavingProfile(true)
    try {
      await updateMyProfile({
        name: name.trim(),
        phone: phone.trim() ? phone.trim() : null,
        whatsappNumber: cleanWa ? cleanWa : undefined,
        whatsappOptIn,
        ticketMode,
        fbPreference,
      })
      showToast({
        title: 'Profile & messaging preferences saved',
        variant: 'success',
      })
      onProfileUpdated()
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      const mapped: Record<string, string> = {}
      for (const f of apiErr.errors) {
        mapped[f.field] = f.message
      }
      if (Object.keys(mapped).length === 0) {
        mapped.form = apiErr.detail
      }
      setProfileErrors(mapped)
    } finally {
      setSavingProfile(false)
    }
  }

  const handleChangePassword = async (e: FormEvent) => {
    e.preventDefault()
    const nextErrs: Record<string, string> = {}

    if (!currentPassword) {
      nextErrs.currentPassword = 'Current password is required'
    }
    const newPassErr = validatePasswordPolicy(newPassword)
    if (newPassErr) {
      nextErrs.newPassword = newPassErr
    }
    if (confirmPassword !== newPassword) {
      nextErrs.confirmPassword = 'Passwords do not match'
    }

    if (Object.keys(nextErrs).length > 0) {
      setPasswordErrors(nextErrs)
      return
    }

    setPasswordErrors({})
    setUpdatingPassword(true)
    try {
      await changeMyPassword({ currentPassword, newPassword })
      showToast({
        title: 'Password updated',
        description: 'All active sessions were revoked. Please sign in with your new password.',
        variant: 'success',
      })
      await onLogout(false)
    } catch (err) {
      const apiErr = isApiError(err) ? err : normalizeApiError(err)
      setPasswordErrors({
        form: apiErr.detail || 'Current password is incorrect',
      })
    } finally {
      setUpdatingPassword(false)
    }
  }

  const { theme } = useTheme()
  const { ids: localWatchlistIds, toggle: toggleLocalWatchlist } = useWatchlist()

  const [preferredGenres, setPreferredGenres] = useState<string[]>([])
  const [preferredLanguages, setPreferredLanguages] = useState<string[]>([])
  const [savingPrefs, setSavingPrefs] = useState(false)
  const [watchlist, setWatchlist] = useState<WatchlistItemDto[]>([])

  useEffect(() => {
    const controller = new AbortController()
    getMyPreferences(controller.signal)
      .then((prefs) => {
        if (!controller.signal.aborted) {
          setPreferredGenres(prefs.preferredGenres)
          setPreferredLanguages(prefs.preferredLanguages)
        }
      })
      .catch(() => {})

    getMyWatchlist(controller.signal)
      .then((items) => {
        if (!controller.signal.aborted) {
          setWatchlist(items)
        }
      })
      .catch(() => {})

    return () => controller.abort()
  }, [])

  const togglePreferenceChip = async (
    kind: 'genre' | 'language',
    value: string,
  ) => {
    const nextGenres =
      kind === 'genre'
        ? preferredGenres.includes(value)
          ? preferredGenres.filter((g) => g !== value)
          : [...preferredGenres, value]
        : preferredGenres
    const nextLanguages =
      kind === 'language'
        ? preferredLanguages.includes(value)
          ? preferredLanguages.filter((l) => l !== value)
          : [...preferredLanguages, value]
        : preferredLanguages

    setPreferredGenres(nextGenres)
    setPreferredLanguages(nextLanguages)
    setSavingPrefs(true)
    try {
      await updateMyPreferences({
        preferredGenres: nextGenres,
        preferredLanguages: nextLanguages,
      })
      showToast({ title: 'Preferences saved', variant: 'success' })
    } catch {
      // Non-blocking when endpoint unavailable
    } finally {
      setSavingPrefs(false)
    }
  }

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      {/* Profile Header Banner */}
      <Card>
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-4">
            <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-crimson text-lg font-extrabold text-text-inverse">
              {initials || 'CP'}
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-xl font-extrabold text-text-primary">{profile.name}</h1>
                <Badge variant="neutral">{profile.role}</Badge>
              </div>
              <p className="text-sm text-text-secondary">{profile.email}</p>
            </div>
          </div>

          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" size="sm" onClick={() => void onLogout(false)}>
              Sign Out
            </Button>
            <Button variant="ghost" size="sm" onClick={() => void onLogout(true)}>
              Sign Out All Sessions
            </Button>
          </div>
        </div>
      </Card>

      {/* Personal Info & WhatsApp Messaging Preferences */}
      <Card>
        <h2 className="text-lg font-bold text-text-primary">
          Personal Info &amp; Messaging Preferences
        </h2>

        {profileErrors.form && (
          <p role="alert" className="mt-3 rounded-lg bg-danger-bg px-3 py-2 text-xs font-medium text-danger">
            {profileErrors.form}
          </p>
        )}

        <form onSubmit={(e) => void handleSaveProfile(e)} className="mt-4 space-y-5">
          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Full Name" htmlFor="profile-name" required error={profileErrors.name}>
              <Input
                id="profile-name"
                value={name}
                invalid={Boolean(profileErrors.name)}
                onChange={(e) => setName(e.target.value)}
              />
            </FormField>

            <FormField label="Email (Immutable)" htmlFor="profile-email">
              <Input id="profile-email" value={profile.email} readOnly disabled />
            </FormField>

            <FormField label="Phone Number" htmlFor="profile-phone" error={profileErrors.phone}>
              <Input
                id="profile-phone"
                value={phone}
                placeholder="+919876543210"
                invalid={Boolean(profileErrors.phone)}
                onChange={(e) => setPhone(e.target.value)}
              />
            </FormField>
          </div>

          {/* WhatsApp Consent Card */}
          <div className="space-y-3 rounded-xl border border-border bg-surface-subtle p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-sm font-bold text-text-primary">
                WhatsApp Booking Confirmations (Demo / Test)
              </h3>
              {profile.whatsappNumber ? (
                <Badge variant="info">Saved: {profile.whatsappNumber}</Badge>
              ) : (
                <Badge variant="neutral">Not linked</Badge>
              )}
            </div>

            {!profile.whatsappNumber && (
              <p className="text-xs text-text-secondary">
                Add an E.164 mobile number and opt in to test WhatsApp confirmations
              </p>
            )}

            <FormField
              label="WhatsApp Number (+91...)"
              htmlFor="profile-wa-number"
              hint="E.164 format required when opt-in is enabled (e.g. +919876543210). Offline MOCK previews work even without opt-in."
              error={profileErrors.whatsappNumber}
            >
              <Input
                id="profile-wa-number"
                value={whatsappNumber}
                placeholder={profile.whatsappNumber ? 'Enter new E.164 number to replace' : '+919876543210'}
                invalid={Boolean(profileErrors.whatsappNumber)}
                onChange={(e) => setWhatsappNumber(e.target.value)}
              />
            </FormField>

            <Checkbox
              label="Receive WhatsApp booking confirmations (Demo/Test)"
              checked={whatsappOptIn}
              onChange={(e) => setWhatsappOptIn(e.target.checked)}
            />

            {profile.whatsappOptedInAt && (
              <p className="text-[11px] text-text-secondary">
                Consent recorded at: {formatUtcInstant(profile.whatsappOptedInAt)}
              </p>
            )}
            <p className="text-[11px] text-text-muted">
              In MOCK mode, CinePulse generates in-app WhatsApp previews without calling Meta.
              In TEST mode, external messages are sent only when opt-in consent is enabled.
            </p>
          </div>

          {/* Ticket Delivery Preference */}
          <div className="space-y-2">
            <p className="text-sm font-bold text-text-primary">Preferred Ticket Delivery Mode</p>
            <div className="grid gap-3 sm:grid-cols-2" role="radiogroup" aria-label="Preferred ticket delivery mode">
              <div className="rounded-xl border border-border p-3">
                <Radio
                  name="profile-ticket-mode"
                  label="M-Ticket (Digital QR)"
                  checked={ticketMode === 'M_TICKET'}
                  onChange={() => setTicketMode('M_TICKET')}
                />
              </div>
              <div className="rounded-xl border border-border p-3">
                <Radio
                  name="profile-ticket-mode"
                  label="Box Office Pickup"
                  checked={ticketMode === 'BOX_OFFICE_PICKUP'}
                  onChange={() => setTicketMode('BOX_OFFICE_PICKUP')}
                />
              </div>
            </div>
          </div>

          <Toggle
            label="Show F&B Prompts"
            checked={fbPreference}
            onChange={setFbPreference}
          />

          <Button type="submit" loading={savingProfile}>
            Save Profile &amp; Messaging Preferences
          </Button>
        </form>
      </Card>

      {/* Push Notifications & Registered Devices */}
      <PushNotificationSettingsCard />

      {/* Security Card */}
      <Card>
        <h2 className="text-lg font-bold text-text-primary">Security — Change Password</h2>

        {passwordErrors.form && (
          <p role="alert" className="mt-3 rounded-lg bg-danger-bg px-3 py-2 text-xs font-medium text-danger">
            {passwordErrors.form}
          </p>
        )}

        <form onSubmit={(e) => void handleChangePassword(e)} className="mt-4 space-y-4">
          <FormField
            label="Current Password"
            htmlFor="current-password"
            required
            error={passwordErrors.currentPassword}
          >
            <PasswordInput
              id="current-password"
              value={currentPassword}
              autoComplete="current-password"
              invalid={Boolean(passwordErrors.currentPassword)}
              onChange={(e) => setCurrentPassword(e.target.value)}
            />
          </FormField>

          <div className="grid gap-4 sm:grid-cols-2">
            <FormField
              label="New Password"
              htmlFor="new-password"
              required
              error={passwordErrors.newPassword}
            >
              <PasswordInput
                id="new-password"
                value={newPassword}
                autoComplete="new-password"
                invalid={Boolean(passwordErrors.newPassword)}
                onChange={(e) => setNewPassword(e.target.value)}
              />
            </FormField>

            <FormField
              label="Confirm Password"
              htmlFor="confirm-new-password"
              required
              error={passwordErrors.confirmPassword}
            >
              <PasswordInput
                id="confirm-new-password"
                value={confirmPassword}
                autoComplete="new-password"
                invalid={Boolean(passwordErrors.confirmPassword)}
                onChange={(e) => setConfirmPassword(e.target.value)}
              />
            </FormField>
          </div>

          <Button type="submit" variant="secondary" loading={updatingPassword}>
            Update Password
          </Button>
        </form>
      </Card>

      {/* Taste & Theme Preferences + Saved Watchlist */}
      <Card className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold text-text-primary">Discovery Preferences &amp; Watchlist</h2>
            <p className="text-xs text-text-secondary">
              Active Theme: <span className="font-semibold text-text-primary">{theme.name}</span>
              {savingPrefs ? ' · Saving…' : ''}
            </p>
          </div>
          <Badge variant="neutral">{watchlist.length || localWatchlistIds.length} saved</Badge>
        </div>

        <div className="space-y-3">
          <div>
            <p className="mb-1.5 text-xs font-semibold text-text-secondary uppercase">
              Preferred Genres
            </p>
            <div className="flex flex-wrap gap-2">
              {['Action', 'Drama', 'Sci-Fi', 'Thriller', 'Comedy', 'Romance'].map((genre) => {
                const active = preferredGenres.includes(genre)
                return (
                  <button
                    key={genre}
                    type="button"
                    aria-pressed={active}
                    onClick={() => void togglePreferenceChip('genre', genre)}
                    className={cn(
                      'rounded-full border px-3 py-1 text-xs font-semibold transition-colors',
                      active
                        ? 'border-crimson bg-crimson text-text-inverse'
                        : 'border-border bg-surface-subtle text-text-primary hover:border-crimson/40',
                    )}
                  >
                    {genre}
                  </button>
                )
              })}
            </div>
          </div>

          <div>
            <p className="mb-1.5 text-xs font-semibold text-text-secondary uppercase">
              Preferred Languages
            </p>
            <div className="flex flex-wrap gap-2">
              {['Hindi', 'English', 'Marathi', 'Tamil', 'Telugu', 'Malayalam'].map((lang) => {
                const active = preferredLanguages.includes(lang)
                return (
                  <button
                    key={lang}
                    type="button"
                    aria-pressed={active}
                    onClick={() => void togglePreferenceChip('language', lang)}
                    className={cn(
                      'rounded-full border px-3 py-1 text-xs font-semibold transition-colors',
                      active
                        ? 'border-crimson bg-crimson text-text-inverse'
                        : 'border-border bg-surface-subtle text-text-primary hover:border-crimson/40',
                    )}
                  >
                    {lang}
                  </button>
                )
              })}
            </div>
          </div>
        </div>

        <div className="border-t border-border pt-4">
          <p className="mb-2 text-xs font-semibold text-text-secondary uppercase">Saved Watchlist</p>
          {watchlist.length > 0 ? (
            <div className="grid gap-2.5 sm:grid-cols-2">
              {watchlist.map((item) => (
                <div
                  key={item.movieId}
                  className="flex items-center justify-between gap-3 rounded-xl border border-border bg-surface-subtle px-3 py-2"
                >
                  <Link
                    to={`/movies/${item.movieId}`}
                    className="min-w-0 flex-1 text-sm font-semibold text-text-primary hover:text-crimson"
                  >
                    <p className="truncate">{item.title}</p>
                    <p className="text-[11px] text-text-secondary">
                      {item.certification ? `${item.certification} · ` : ''}
                      {item.releaseDate}
                    </p>
                  </Link>
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    onClick={() => {
                      toggleLocalWatchlist(item.movieId)
                      setWatchlist((prev) => prev.filter((w) => w.movieId !== item.movieId))
                      removeFromMyWatchlist(item.movieId).catch(() => {})
                    }}
                  >
                    Remove
                  </Button>
                </div>
              ))}
            </div>
          ) : localWatchlistIds.length > 0 ? (
            <p className="text-xs text-text-secondary">
              {localWatchlistIds.length} movie(s) saved in browser watchlist.{' '}
              <Link to="/movies" className="font-semibold text-crimson hover:underline">
                Browse Movies ›
              </Link>
            </p>
          ) : (
            <p className="text-xs text-text-secondary">
              No saved movies yet. Bookmark any film from Home or Movies to save it here.
            </p>
          )}
        </div>
      </Card>

      {/* CinePulse Rewards (Demo) */}
      <RewardsSummaryCard />

      {/* Quick Links */}
      <Card className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-4 text-sm font-semibold">
          <Link to="/bookings" className="text-crimson hover:underline">
            View My Bookings
          </Link>
          <Link to="/notifications" className="text-crimson hover:underline">
            View Notifications
          </Link>
          <Link to="/help" className="text-crimson hover:underline">
            Help &amp; Support
          </Link>
        </div>
      </Card>
    </div>
  )
}

function RewardsSummaryCard() {
  const loadLoyalty = useCallback((signal: AbortSignal) => getMyLoyalty(signal), [])
  const { data } = useAsync<LoyaltySummaryDto>(loadLoyalty, [])

  return (
    <Card className="space-y-3 border-[var(--color-gold)]/30">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div className="flex items-center gap-2">
            <h2 className="font-display text-lg font-bold text-text-primary">CinePulse Rewards</h2>
            <Badge variant="warning">Demo Programme · No Cash Value</Badge>
          </div>
          <p className="text-xs text-text-secondary">
            Earn simulated loyalty points on confirmed bookings &amp; events.
          </p>
        </div>
        <div className="text-right">
          <p className="font-display text-2xl font-extrabold text-[var(--color-gold)]">
            {data?.pointsBalance ?? 0} pts
          </p>
          <p className="text-[11px] text-text-muted">
            Lifetime earned: {data?.lifetimeEarned ?? 0} pts
          </p>
        </div>
      </div>
      {data && data.transactions.length > 0 && (
        <ul className="divide-y divide-border rounded-xl border border-border bg-surface-subtle text-xs">
          {data.transactions.slice(0, 4).map((tx) => (
            <li key={tx.id} className="flex items-center justify-between px-3 py-2">
              <span className="text-text-secondary">{tx.reason}</span>
              <span className="font-bold text-success">+{tx.deltaPoints} pts</span>
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}

export default ProfilePage
