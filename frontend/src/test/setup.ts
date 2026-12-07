import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'

configure({ asyncUtilTimeout: 5000 })
import { afterAll, afterEach, beforeAll, vi } from 'vitest'
import { server } from './mswServer'

export function setDesktopViewport(isDesktop: boolean): void {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    configurable: true,
    value: vi.fn().mockImplementation((query: string) => ({
      matches: (query.includes('768px') || query.includes('1024px')) ? isDesktop : false,
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    })),
  })
}

beforeAll(() => {
  setDesktopViewport(true)
  server.listen({ onUnhandledFrame: 'error' })
})

afterEach(() => {
  cleanup()
  server.resetHandlers()
  localStorage.clear()
  sessionStorage.clear()
  document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/'
  setDesktopViewport(true)
})

afterAll(() => {
  server.close()
})
