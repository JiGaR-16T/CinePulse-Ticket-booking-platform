import { createContext, useContext } from 'react'
import type { SelectedCity } from '../lib/storage'

export interface CityContextValue {
  selectedCity: SelectedCity | null
  setSelectedCity: (city: SelectedCity | null) => void
  isCityModalOpen: boolean
  openCityModal: () => void
  closeCityModal: () => void
}

export const CityContext = createContext<CityContextValue | null>(null)

export function useCity(): CityContextValue {
  const ctx = useContext(CityContext)
  if (!ctx) {
    throw new Error('useCity must be used within a CityProvider')
  }
  return ctx
}
