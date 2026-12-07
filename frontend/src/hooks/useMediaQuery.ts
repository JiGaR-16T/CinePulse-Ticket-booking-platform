import { useEffect, useState } from 'react'

export function useMediaQuery(query: string): boolean {
  const getMatches = (): boolean => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return false
    }
    return window.matchMedia(query).matches
  }

  const [matches, setMatches] = useState<boolean>(getMatches)

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return
    }
    const mediaQueryList = window.matchMedia(query)
    const updateMatch = () => setMatches(mediaQueryList.matches)
    updateMatch()

    if (typeof mediaQueryList.addEventListener === 'function') {
      mediaQueryList.addEventListener('change', updateMatch)
      return () => mediaQueryList.removeEventListener('change', updateMatch)
    }
    mediaQueryList.addListener(updateMatch)
    return () => mediaQueryList.removeListener(updateMatch)
  }, [query])

  return matches
}
