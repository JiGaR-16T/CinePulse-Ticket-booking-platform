import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { useEffect } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useCity } from '../app/city-context'
import { CityProvider } from '../app/CityProvider'
import { CitySelectorModal } from '../features/discovery/CitySelectorModal'
import { findNearestCity } from '../lib/cityGeo'
import { detectCurrentCoordinates, type CapacitorGeolocationLike } from '../platform'
import * as geolocationModule from '../platform/geolocation'
import type { CityDto } from '../types'
import { server } from './mswServer'

const TEST_CITIES: CityDto[] = [
  { id: 1, name: 'Mumbai', state: 'Maharashtra', isPopular: true },
  { id: 2, name: 'Bengaluru', state: 'Karnataka', isPopular: true },
  { id: 5, name: 'Pune', state: 'Maharashtra', isPopular: true },
  { id: 7, name: 'Aurangabad', state: 'Maharashtra', isPopular: false },
  { id: 8, name: 'Aurangabad', state: 'Bihar', isPopular: false },
]

function OpenCityModalOnMount() {
  const { openCityModal } = useCity()
  useEffect(() => {
    openCityModal()
  }, [openCityModal])
  return null
}

function renderCityModal() {
  return render(
    <CityProvider>
      <OpenCityModalOnMount />
      <CitySelectorModal />
    </CityProvider>,
  )
}

describe('Select City Geolocation (Capacitor + Web)', () => {
  beforeEach(() => {
    localStorage.clear()
    server.use(
      http.get('*/api/v1/cities', ({ request }) => {
        const search = (new URL(request.url).searchParams.get('search') ?? '').trim().toLowerCase()
        const filtered = search
          ? TEST_CITIES.filter(
              (c) =>
                c.name.toLowerCase().includes(search) || c.state.toLowerCase().includes(search),
            )
          : TEST_CITIES
        return HttpResponse.json(filtered)
      }),
    )
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('requests runtime permissions on Capacitor Android and resolves coordinates', async () => {
    const plugin: CapacitorGeolocationLike = {
      checkPermissions: vi.fn(async () => ({
        location: 'prompt' as const,
        coarseLocation: 'prompt' as const,
      })),
      requestPermissions: vi.fn(async () => ({
        location: 'prompt' as const,
        coarseLocation: 'granted' as const,
      })),
      getCurrentPosition: vi.fn(async () => ({
        coords: { latitude: 18.5204, longitude: 73.8567 },
      })),
    }

    const result = await detectCurrentCoordinates({
      nativeOverride: true,
      geolocationPlugin: plugin,
    })

    expect(plugin.checkPermissions).toHaveBeenCalledTimes(1)
    expect(plugin.requestPermissions).toHaveBeenCalledWith({
      permissions: ['location', 'coarseLocation'],
    })
    expect(plugin.getCurrentPosition).toHaveBeenCalledWith({
      enableHighAccuracy: false,
      timeout: 10000,
      maximumAge: 60000,
      enableLocationFallback: true,
    })
    expect(result).toEqual({
      ok: true,
      coords: { latitude: 18.5204, longitude: 73.8567 },
    })
  })

  it('classifies permission denied, location disabled, and GPS timeout on Capacitor Android', async () => {
    const deniedPlugin: CapacitorGeolocationLike = {
      checkPermissions: vi.fn(async () => ({
        location: 'prompt' as const,
        coarseLocation: 'prompt' as const,
      })),
      requestPermissions: vi.fn(async () => ({
        location: 'denied' as const,
        coarseLocation: 'denied' as const,
      })),
      getCurrentPosition: vi.fn(),
    }
    const denied = await detectCurrentCoordinates({
      nativeOverride: true,
      geolocationPlugin: deniedPlugin,
    })
    expect(denied.ok).toBe(false)
    if (!denied.ok) {
      expect(denied.reason).toBe('permission_denied')
      expect(denied.message).toMatch(/permission was denied/i)
    }
    expect(deniedPlugin.getCurrentPosition).not.toHaveBeenCalled()

    const disabledPlugin: CapacitorGeolocationLike = {
      checkPermissions: vi.fn(async () => {
        throw new Error('Location services are not enabled')
      }),
      requestPermissions: vi.fn(),
      getCurrentPosition: vi.fn(),
    }
    const disabled = await detectCurrentCoordinates({
      nativeOverride: true,
      geolocationPlugin: disabledPlugin,
    })
    expect(disabled.ok).toBe(false)
    if (!disabled.ok) {
      expect(disabled.reason).toBe('location_disabled')
      expect(disabled.message).toMatch(/turned off/i)
    }

    const timeoutPlugin: CapacitorGeolocationLike = {
      checkPermissions: vi.fn(async () => ({
        location: 'granted' as const,
        coarseLocation: 'granted' as const,
      })),
      requestPermissions: vi.fn(),
      getCurrentPosition: vi.fn(async () => {
        throw Object.assign(new Error('Location timeout'), { code: 'OS-PLUG-GLOC-0010' })
      }),
    }
    const timedOut = await detectCurrentCoordinates({
      nativeOverride: true,
      geolocationPlugin: timeoutPlugin,
    })
    expect(timedOut.ok).toBe(false)
    if (!timedOut.ok) {
      expect(timedOut.reason).toBe('timeout')
      expect(timedOut.message).toMatch(/timed out/i)
    }
  })

  it('matches the nearest city from loaded cities and disambiguates duplicate city names', () => {
    const bengaluruMatch = findNearestCity(TEST_CITIES, {
      latitude: 12.95,
      longitude: 77.6,
    })
    expect(bengaluruMatch?.city.name).toBe('Bengaluru')
    expect(bengaluruMatch?.matchedByCoordinates).toBe(true)

    const aurangabadBiharMatch = findNearestCity(TEST_CITIES, {
      latitude: 24.75,
      longitude: 84.37,
    })
    expect(aurangabadBiharMatch?.city.name).toBe('Aurangabad')
    expect(aurangabadBiharMatch?.city.state).toBe('Bihar')
  })

  it('selects and persists the nearest city in CitySelectorModal when location succeeds', async () => {
    vi.spyOn(geolocationModule, 'detectCurrentCoordinates').mockResolvedValue({
      ok: true,
      coords: { latitude: 18.53, longitude: 73.85 },
    })

    renderCityModal()
    await screen.findByRole('button', { name: /Pune,\s*Maharashtra/i })

    fireEvent.click(screen.getByRole('button', { name: 'Detect Current Location' }))

    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    })
    expect(JSON.parse(localStorage.getItem('cinepulse_selected_city') || '{}').name).toBe('Pune')
  })

  it('shows friendly messages for denied, location-off, and timeout and keeps manual city search working', async () => {
    const detectSpy = vi.spyOn(geolocationModule, 'detectCurrentCoordinates')

    detectSpy.mockResolvedValueOnce({
      ok: false,
      reason: 'permission_denied',
      message:
        'Location permission was denied. Allow Location access in App Settings to auto-detect, or search for your city below.',
    })
    detectSpy.mockResolvedValueOnce({
      ok: false,
      reason: 'location_disabled',
      message:
        'Location services are turned off on your device. Turn on Location (GPS) and try again, or search for your city below.',
    })
    detectSpy.mockResolvedValueOnce({
      ok: false,
      reason: 'timeout',
      message:
        'Location detection timed out while waiting for a GPS fix. Try again or search for your city below.',
    })

    renderCityModal()
    await screen.findByRole('button', { name: /Mumbai,\s*Maharashtra/i })

    const detectBtn = screen.getByRole('button', { name: 'Detect Current Location' })

    fireEvent.click(detectBtn)
    expect(await screen.findByRole('alert')).toHaveTextContent(/permission was denied/i)

    fireEvent.click(detectBtn)
    expect(await screen.findByRole('alert')).toHaveTextContent(/turned off/i)

    fireEvent.click(detectBtn)
    expect(await screen.findByRole('alert')).toHaveTextContent(/timed out/i)

    // Manual city search still works after location errors
    fireEvent.change(screen.getByLabelText('Search for your city'), {
      target: { value: 'Beng' },
    })
    const bengaluruBtn = await screen.findByRole('button', { name: /Bengaluru,\s*Karnataka/i })
    fireEvent.click(bengaluruBtn)

    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    })
    expect(JSON.parse(localStorage.getItem('cinepulse_selected_city') || '{}').name).toBe(
      'Bengaluru',
    )
  })

  it('shows a clear server-unreachable message when backend cannot be reached instead of failing silently', async () => {
    server.use(
      http.get('*/api/v1/cities', () => HttpResponse.error()),
    )

    renderCityModal()
    expect(await screen.findByText('Unable to load cities')).toBeInTheDocument()

    const detectBtn = screen.getByRole('button', { name: 'Detect Current Location' })
    expect(detectBtn).toBeEnabled()
    fireEvent.click(detectBtn)

    expect(await screen.findByText(/Can't reach server/i)).toBeInTheDocument()
    expect(screen.getByLabelText('Search for your city')).toBeEnabled()
  })
})
