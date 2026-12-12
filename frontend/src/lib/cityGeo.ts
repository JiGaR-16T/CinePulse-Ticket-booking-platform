import type { CityDto } from '../types'
import type { Coordinates } from '../platform'

const CITY_STATE_COORDINATES: Record<string, Coordinates> = {
  'ahmedabad|gujarat': { latitude: 23.0225, longitude: 72.5714 },
  'aurangabad|bihar': { latitude: 24.752, longitude: 84.3742 },
  'aurangabad|maharashtra': { latitude: 19.8762, longitude: 75.3433 },
  'bengaluru|karnataka': { latitude: 12.9716, longitude: 77.5946 },
  'bangalore|karnataka': { latitude: 12.9716, longitude: 77.5946 },
  'bhopal|madhya pradesh': { latitude: 23.2599, longitude: 77.4126 },
  'bhubaneswar|odisha': { latitude: 20.2961, longitude: 85.8245 },
  'chandigarh|chandigarh': { latitude: 30.7333, longitude: 76.7794 },
  'chennai|tamil nadu': { latitude: 13.0827, longitude: 80.2707 },
  'coimbatore|tamil nadu': { latitude: 11.0168, longitude: 76.9558 },
  'delhi|delhi': { latitude: 28.6139, longitude: 77.209 },
  'new delhi|delhi': { latitude: 28.6139, longitude: 77.209 },
  'gurugram|haryana': { latitude: 28.4595, longitude: 77.0266 },
  'guwahati|assam': { latitude: 26.1445, longitude: 91.7362 },
  'hyderabad|telangana': { latitude: 17.385, longitude: 78.4867 },
  'indore|madhya pradesh': { latitude: 22.7196, longitude: 75.8577 },
  'jaipur|rajasthan': { latitude: 26.9124, longitude: 75.7873 },
  'kochi|kerala': { latitude: 9.9312, longitude: 76.2673 },
  'kolkata|west bengal': { latitude: 22.5726, longitude: 88.3639 },
  'lucknow|uttar pradesh': { latitude: 26.8467, longitude: 80.9462 },
  'mumbai|maharashtra': { latitude: 19.076, longitude: 72.8777 },
  'nagpur|maharashtra': { latitude: 21.1458, longitude: 79.0882 },
  'nashik|maharashtra': { latitude: 19.9975, longitude: 73.7898 },
  'noida|uttar pradesh': { latitude: 28.5355, longitude: 77.391 },
  'patna|bihar': { latitude: 25.5941, longitude: 85.1376 },
  'pune|maharashtra': { latitude: 18.5204, longitude: 73.8567 },
  'rajkot|gujarat': { latitude: 22.3039, longitude: 70.8022 },
  'surat|gujarat': { latitude: 21.1702, longitude: 72.8311 },
  'thiruvananthapuram|kerala': { latitude: 8.5241, longitude: 76.9366 },
  'vadodara|gujarat': { latitude: 22.3072, longitude: 73.1812 },
  'visakhapatnam|andhra pradesh': { latitude: 17.6868, longitude: 83.2185 },
}

const CITY_NAME_COORDINATES: Record<string, Coordinates> = {
  ahmedabad: { latitude: 23.0225, longitude: 72.5714 },
  bengaluru: { latitude: 12.9716, longitude: 77.5946 },
  bangalore: { latitude: 12.9716, longitude: 77.5946 },
  chandigarh: { latitude: 30.7333, longitude: 76.7794 },
  chennai: { latitude: 13.0827, longitude: 80.2707 },
  delhi: { latitude: 28.6139, longitude: 77.209 },
  hyderabad: { latitude: 17.385, longitude: 78.4867 },
  jaipur: { latitude: 26.9124, longitude: 75.7873 },
  kochi: { latitude: 9.9312, longitude: 76.2673 },
  kolkata: { latitude: 22.5726, longitude: 88.3639 },
  lucknow: { latitude: 26.8467, longitude: 80.9462 },
  mumbai: { latitude: 19.076, longitude: 72.8777 },
  pune: { latitude: 18.5204, longitude: 73.8567 },
  surat: { latitude: 21.1702, longitude: 72.8311 },
  vadodara: { latitude: 22.3072, longitude: 73.1812 },
}

function toRadians(deg: number): number {
  return (deg * Math.PI) / 180
}

export function haversineDistanceKm(a: Coordinates, b: Coordinates): number {
  const earthRadiusKm = 6371
  const dLat = toRadians(b.latitude - a.latitude)
  const dLon = toRadians(b.longitude - a.longitude)
  const lat1 = toRadians(a.latitude)
  const lat2 = toRadians(b.latitude)

  const sinLat = Math.sin(dLat / 2)
  const sinLon = Math.sin(dLon / 2)
  const h = sinLat * sinLat + Math.cos(lat1) * Math.cos(lat2) * sinLon * sinLon
  return 2 * earthRadiusKm * Math.asin(Math.min(1, Math.sqrt(h)))
}

function lookupCityCoordinates(city: CityDto): Coordinates | null {
  const nameKey = city.name.trim().toLowerCase()
  const stateKey = city.state.trim().toLowerCase()
  return CITY_STATE_COORDINATES[`${nameKey}|${stateKey}`] ?? CITY_NAME_COORDINATES[nameKey] ?? null
}

export interface NearestCityMatch {
  city: CityDto
  matchedByCoordinates: boolean
  distanceKm: number | null
}

export function findNearestCity(
  cities: readonly CityDto[],
  coords: Coordinates,
): NearestCityMatch | null {
  if (cities.length === 0) return null

  let bestCity: CityDto | null = null
  let bestDistance = Number.POSITIVE_INFINITY

  for (const city of cities) {
    const cityCoords = lookupCityCoordinates(city)
    if (!cityCoords) continue
    const dist = haversineDistanceKm(coords, cityCoords)
    if (dist < bestDistance) {
      bestDistance = dist
      bestCity = city
    }
  }

  if (bestCity) {
    return {
      city: bestCity,
      matchedByCoordinates: true,
      distanceKm: bestDistance,
    }
  }

  const fallback = cities.find((c) => c.isPopular) ?? cities[0]
  return {
    city: fallback,
    matchedByCoordinates: false,
    distanceKm: null,
  }
}
