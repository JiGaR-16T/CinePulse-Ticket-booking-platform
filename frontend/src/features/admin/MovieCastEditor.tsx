import { Button } from '../../components/ui/Button'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Select'
import type { CastRoleType } from '../../types'

export interface EditableCastRow {
  key: string
  personName: string
  roleType: CastRoleType
  characterName: string
}

export interface MovieCastEditorProps {
  rows: EditableCastRow[]
  onChange: (nextRows: EditableCastRow[]) => void
  error?: string
}

export function MovieCastEditor({ rows, onChange, error }: MovieCastEditorProps) {
  const addRow = () => {
    onChange([
      ...rows,
      {
        key: `cast-${Date.now()}-${rows.length}`,
        personName: '',
        roleType: 'ACTOR',
        characterName: '',
      },
    ])
  }

  const updateRow = (index: number, patch: Partial<EditableCastRow>) => {
    const next = [...rows]
    next[index] = { ...next[index], ...patch }
    onChange(next)
  }

  const removeRow = (index: number) => {
    onChange(rows.filter((_, i) => i !== index))
  }

  const moveRow = (index: number, direction: -1 | 1) => {
    const target = index + direction
    if (target < 0 || target >= rows.length) return
    const next = [...rows]
    const [item] = next.splice(index, 1)
    next.splice(target, 0, item)
    onChange(next)
  }

  return (
    <fieldset className="space-y-3 rounded-lg border border-border p-3">
      <div className="flex items-center justify-between gap-2">
        <legend className="px-1 text-xs font-semibold text-text-primary">
          Cast &amp; Crew (ordered for display)
        </legend>
        <Button size="sm" variant="secondary" onClick={addRow}>
          Add Cast Row
        </Button>
      </div>

      <p className="text-[11px] text-text-muted">
        Stores person name, role type, character name, and display order per movie_cast schema.
      </p>

      {rows.length === 0 ? (
        <p className="text-xs text-text-muted">No cast entries added yet.</p>
      ) : (
        <div className="space-y-2">
          {rows.map((row, idx) => (
            <div
              key={row.key}
              className="grid grid-cols-1 gap-2 rounded-lg border border-border bg-canvas/50 p-2.5 sm:grid-cols-12 sm:items-center"
            >
              <div className="sm:col-span-4">
                <label className="sr-only" htmlFor={`cast-person-${row.key}`}>
                  Person name #{idx + 1}
                </label>
                <Input
                  id={`cast-person-${row.key}`}
                  value={row.personName}
                  onChange={(e) => updateRow(idx, { personName: e.target.value })}
                  placeholder="Person name *"
                  aria-label={`Cast person name ${idx + 1}`}
                  maxLength={120}
                />
              </div>

              <div className="sm:col-span-3">
                <label className="sr-only" htmlFor={`cast-role-${row.key}`}>
                  Role type #{idx + 1}
                </label>
                <Select
                  id={`cast-role-${row.key}`}
                  value={row.roleType}
                  aria-label={`Cast role type ${idx + 1}`}
                  onChange={(e) => updateRow(idx, { roleType: e.target.value as CastRoleType })}
                >
                  <option value="ACTOR">ACTOR</option>
                  <option value="DIRECTOR">DIRECTOR</option>
                  <option value="CREW">CREW</option>
                </Select>
              </div>

              <div className="sm:col-span-3">
                <label className="sr-only" htmlFor={`cast-char-${row.key}`}>
                  Character name #{idx + 1}
                </label>
                <Input
                  id={`cast-char-${row.key}`}
                  value={row.characterName}
                  onChange={(e) => updateRow(idx, { characterName: e.target.value })}
                  placeholder="Character (optional)"
                  aria-label={`Cast character name ${idx + 1}`}
                  maxLength={120}
                />
              </div>

              <div className="flex items-center justify-end gap-1 sm:col-span-2">
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={idx === 0}
                  aria-label={`Move cast row ${idx + 1} up`}
                  onClick={() => moveRow(idx, -1)}
                >
                  ↑
                </Button>
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={idx === rows.length - 1}
                  aria-label={`Move cast row ${idx + 1} down`}
                  onClick={() => moveRow(idx, 1)}
                >
                  ↓
                </Button>
                <Button
                  size="sm"
                  variant="danger"
                  aria-label={`Remove cast row ${idx + 1}`}
                  onClick={() => removeRow(idx)}
                >
                  ×
                </Button>
              </div>
            </div>
          ))}
        </div>
      )}

      {error && (
        <p role="alert" className="text-xs font-medium text-danger">
          {error}
        </p>
      )}
    </fieldset>
  )
}
