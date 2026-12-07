import { type ReactNode, useCallback, useMemo, useState } from 'react'
import { CityContext } from './city-context'
import { loadPersistedCity, savePersistedCity, type SelectedCity } from '../lib/storage'

export function CityProvider({ children }: { children: ReactNode }) {
  const [selectedCity, setSelectedCityState] = useState<SelectedCity | null>(() =>
    loadPersistedCity(),
  )
  const [isCityModalOpen, setIsCityModalOpen] = useState(false)

  const setSelectedCity = useCallback((city: SelectedCity | null) => {
    setSelectedCityState(city)
    savePersistedCity(city)
  }, [])

  const openCityModal = useCallback(() => {
    setIsCityModalOpen(true)
  }, [])

  const closeCityModal = useCallback(() => {
    setIsCityModalOpen(false)
  }, [])

  const value = useMemo(
    () => ({
      selectedCity,
      setSelectedCity,
      isCityModalOpen,
      openCityModal,
      closeCityModal,
    }),
    [selectedCity, setSelectedCity, isCityModalOpen, openCityModal, closeCityModal],
  )

  return <CityContext.Provider value={value}>{children}</CityContext.Provider>
}
