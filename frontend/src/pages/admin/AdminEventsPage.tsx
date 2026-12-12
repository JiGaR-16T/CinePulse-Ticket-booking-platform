import { useCallback, useState } from 'react'
import { createAdminEvent, deactivateAdminEvent, getCities, listAdminEvents } from '../../api'
import { useToast } from '../../app/toast-context'
import { EmptyState } from '../../components/common/EmptyState'
import { ErrorState } from '../../components/common/ErrorState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Input } from '../../components/ui/Input'
import { Modal } from '../../components/ui/Modal'
import { Select } from '../../components/ui/Select'
import { Spinner } from '../../components/ui/Spinner'
import { useAsync } from '../../hooks/useAsync'
import { formatUtcInstant } from '../../lib/date'
import type { CityDto, EventDto } from '../../types'

export function AdminEventsPage() {
  const { showToast } = useToast()
  const [modalOpen, setModalOpen] = useState(false)
  const [saving, setSaving] = useState(false)

  const [title, setTitle] = useState('')
  const [category, setCategory] = useState('CONCERT')
  const [cityId, setCityId] = useState('')
  const [venueName, setVenueName] = useState('')
  const [artistName, setArtistName] = useState('')
  const [description, setDescription] = useState('')
  const [eventDate, setEventDate] = useState(() =>
    new Date(Date.now() + 5 * 86400_000).toISOString().slice(0, 16),
  )
  const [basePrice, setBasePrice] = useState('799')
  const [availableSeats, setAvailableSeats] = useState('120')

  const loadData = useCallback(async () => {
    const [events, cities] = await Promise.all([listAdminEvents(), getCities(undefined)])
    return { events, cities }
  }, [])

  const { data, error, loading, refetch } = useAsync<{ events: EventDto[]; cities: CityDto[] }>(
    loadData,
    [],
  )

  const handleCreate = async () => {
    const targetCity = Number(cityId || data?.cities[0]?.id || 0)
    if (!title.trim() || !venueName.trim() || !targetCity) {
      showToast({ title: 'Title, city, and venue are required', variant: 'warning' })
      return
    }
    setSaving(true)
    try {
      await createAdminEvent({
        title: title.trim(),
        category,
        cityId: targetCity,
        venueName: venueName.trim(),
        artistName: artistName.trim() || null,
        description: description.trim() || null,
        eventDate: new Date(eventDate).toISOString(),
        basePrice: Number(basePrice) || 499,
        availableSeats: Number(availableSeats) || 100,
        isActive: true,
      })
      showToast({ title: 'Event created', variant: 'success' })
      setModalOpen(false)
      setTitle('')
      setVenueName('')
      setArtistName('')
      setDescription('')
      refetch()
    } catch {
      showToast({ title: 'Failed to create event', variant: 'danger' })
    } finally {
      setSaving(false)
    }
  }

  const handleDeactivate = async (id: number) => {
    try {
      await deactivateAdminEvent(id)
      showToast({ title: 'Event deactivated', variant: 'info' })
      refetch()
    } catch {
      showToast({ title: 'Failed to deactivate event', variant: 'danger' })
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-display text-2xl font-extrabold text-text-primary">Events Management</h1>
          <p className="text-sm text-text-secondary">
            Manage live concerts, stand-up comedy, theatre &amp; sports screenings (demo inventory).
          </p>
        </div>
        <Button onClick={() => setModalOpen(true)}>+ Add Event</Button>
      </div>

      {loading ? (
        <div className="flex justify-center py-12"><Spinner /></div>
      ) : error ? (
        <ErrorState title="Failed to load events" error={error} onRetry={refetch} />
      ) : !data || data.events.length === 0 ? (
        <EmptyState title="No events created yet" description="Create an event to publish it on /events." />
      ) : (
        <div className="grid gap-3 md:grid-cols-2">
          {data.events.map((evt) => (
            <Card key={evt.id} className="flex items-start justify-between gap-3">
              <div className="space-y-1">
                <div className="flex items-center gap-2">
                  <Badge variant="info">{evt.category}</Badge>
                  <Badge variant={evt.isActive ? 'success' : 'neutral'}>
                    {evt.isActive ? 'ACTIVE' : 'INACTIVE'}
                  </Badge>
                </div>
                <h2 className="font-semibold text-text-primary">{evt.title}</h2>
                <p className="text-xs text-text-secondary">
                  {evt.cityName} · {evt.venueName}
                </p>
                <p className="text-xs text-text-muted">
                  {formatUtcInstant(evt.eventDate)} · ₹{Number(evt.basePrice).toFixed(2)} · {evt.availableSeats} seats
                </p>
              </div>
              {evt.isActive && (
                <Button size="sm" variant="secondary" onClick={() => void handleDeactivate(evt.id)}>
                  Deactivate
                </Button>
              )}
            </Card>
          ))}
        </div>
      )}

      <Modal open={modalOpen} onClose={() => setModalOpen(false)} title="Create Demo Event">
        <div className="space-y-3">
          <div className="space-y-1">
            <label htmlFor="evt-title" className="text-xs font-semibold text-text-primary">Event Title</label>
            <Input id="evt-title" value={title} onChange={(e) => setTitle(e.target.value)} />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <label htmlFor="evt-category" className="text-xs font-semibold text-text-primary">Category</label>
              <Select id="evt-category" value={category} onChange={(e) => setCategory(e.target.value)}>
                <option value="CONCERT">CONCERT</option>
                <option value="COMEDY">COMEDY</option>
                <option value="THEATRE">THEATRE</option>
                <option value="SPORTS">SPORTS</option>
                <option value="FESTIVAL">FESTIVAL</option>
              </Select>
            </div>
            <div className="space-y-1">
              <label htmlFor="evt-city" className="text-xs font-semibold text-text-primary">City</label>
              <Select
                id="evt-city"
                value={cityId || String(data?.cities[0]?.id ?? '')}
                onChange={(e) => setCityId(e.target.value)}
              >
                {(data?.cities ?? []).map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </Select>
            </div>
          </div>
          <div className="space-y-1">
            <label htmlFor="evt-venue" className="text-xs font-semibold text-text-primary">Venue Name</label>
            <Input id="evt-venue" value={venueName} onChange={(e) => setVenueName(e.target.value)} />
          </div>
          <div className="space-y-1">
            <label htmlFor="evt-artist" className="text-xs font-semibold text-text-primary">Artist / Host (optional)</label>
            <Input id="evt-artist" value={artistName} onChange={(e) => setArtistName(e.target.value)} />
          </div>
          <div className="grid grid-cols-3 gap-3">
            <div className="space-y-1">
              <label htmlFor="evt-date" className="text-xs font-semibold text-text-primary">Date &amp; Time</label>
              <Input
                id="evt-date"
                type="datetime-local"
                value={eventDate}
                onChange={(e) => setEventDate(e.target.value)}
              />
            </div>
            <div className="space-y-1">
              <label htmlFor="evt-price" className="text-xs font-semibold text-text-primary">Price (₹)</label>
              <Input
                id="evt-price"
                type="number"
                value={basePrice}
                onChange={(e) => setBasePrice(e.target.value)}
              />
            </div>
            <div className="space-y-1">
              <label htmlFor="evt-seats" className="text-xs font-semibold text-text-primary">Seats</label>
              <Input
                id="evt-seats"
                type="number"
                value={availableSeats}
                onChange={(e) => setAvailableSeats(e.target.value)}
              />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <Button variant="secondary" onClick={() => setModalOpen(false)}>Cancel</Button>
            <Button loading={saving} onClick={() => void handleCreate()}>Create Event</Button>
          </div>
        </div>
      </Modal>
    </div>
  )
}

export default AdminEventsPage
