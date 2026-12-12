import { useCallback, useState } from 'react'
import { listSystemSettings, updateSystemSetting } from '../../api'
import { useToast } from '../../app/toast-context'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { Spinner } from '../../components/ui/Spinner'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import type { SystemSettingDto } from '../../types'

export function AdminSettingsPage() {
  const { showToast } = useToast()
  const [drafts, setDrafts] = useState<Record<string, string>>({})
  const [savingKey, setSavingKey] = useState<string | null>(null)

  const loadSettings = useCallback((signal: AbortSignal) => listSystemSettings(signal), [])
  const { data, error, loading, refetch } = useAsync<SystemSettingDto[]>(loadSettings, [])

  const handleSave = async (key: string, currentVal: string) => {
    const nextVal = (drafts[key] ?? currentVal).trim()
    if (!nextVal) return
    setSavingKey(key)
    try {
      await updateSystemSetting(key, nextVal)
      showToast({ title: `Updated ${key}`, variant: 'success' })
      refetch()
    } catch {
      showToast({ title: `Failed to update ${key}`, variant: 'danger' })
    } finally {
      setSavingKey(null)
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-display text-2xl font-extrabold text-text-primary">System Settings</h1>
          <p className="text-sm text-text-secondary">
            Non-secret operational rules &amp; feature toggles. Secrets remain strictly in server environment variables.
          </p>
        </div>
        <Badge variant="info">Non-Secret Config Only</Badge>
      </div>

      {loading ? (
        <div className="flex justify-center py-12"><Spinner /></div>
      ) : error ? (
        <ErrorState title="Failed to load settings" error={error} onRetry={refetch} />
      ) : (
        <div className="grid gap-3">
          {(data ?? []).map((item) => {
            const val = drafts[item.key] ?? item.value
            return (
              <Card key={item.key} className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
                <div className="space-y-1">
                  <p className="font-mono text-xs font-bold text-crimson">{item.key}</p>
                  <p className="text-sm text-text-primary">{item.description}</p>
                  <p className="text-[11px] text-text-muted">Updated {formatUtcInstant(item.updatedAt)}</p>
                </div>
                <div className="flex items-end gap-2 sm:w-72">
                  <div className="flex-1">
                    <Input
                      aria-label={`Value for ${item.key}`}
                      value={val}
                      onChange={(e) => setDrafts((prev) => ({ ...prev, [item.key]: e.target.value }))}
                    />
                  </div>
                  <Button
                    size="sm"
                    loading={savingKey === item.key}
                    onClick={() => void handleSave(item.key, item.value)}
                  >
                    Save
                  </Button>
                </div>
              </Card>
            )
          })}
        </div>
      )}
    </div>
  )
}

export default AdminSettingsPage
