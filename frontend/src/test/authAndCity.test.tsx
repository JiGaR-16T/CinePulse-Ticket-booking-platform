import { act, render, screen, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppProviders } from '../app/AppProviders'
import { useAuth } from '../app/auth-context'
import { useCity } from '../app/city-context'
import { CITY_STORAGE_KEY, WebAuthStorage } from '../lib/storage'
import { server } from './mswServer'

function AuthAndCityProbe() {
  const { status, user, accessToken, csrfToken, login, logout } = useAuth()
  const { selectedCity, setSelectedCity } = useCity()

  return (
    <div>
      <p data-testid="auth-status">{status}</p>
      <p data-testid="auth-user">{user?.email ?? 'none'}</p>
      <p data-testid="auth-token">{accessToken ?? 'none'}</p>
      <p data-testid="auth-csrf">{csrfToken ?? 'none'}</p>
      <p data-testid="city-name">{selectedCity ? `${selectedCity.name}, ${selectedCity.state}` : 'unset'}</p>
      <button
        type="button"
        onClick={() => void login({ email: 'aarav@cinepulse.local', password: 'User@12345' })}
      >
        Do Login
      </button>
      <button type="button" onClick={() => void logout(false)}>
        Do Logout
      </button>
      <button
        type="button"
        onClick={() => setSelectedCity({ id: 1, name: 'Mumbai', state: 'Maharashtra' })}
      >
        Pick Mumbai
      </button>
    </div>
  )
}

describe('AuthProvider and CityProvider', () => {
  it('restores session via silent boot refresh without writing tokens to Web Storage', async () => {
    const storage = new WebAuthStorage()
    server.use(
      http.post('*/api/v1/users/refresh', () =>
        HttpResponse.json({
          accessToken: 'boot-jwt-secret',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'boot-csrf-1',
          user: {
            userId: 2,
            name: 'Aarav',
            email: 'aarav@cinepulse.local',
            role: 'USER',
            ticketMode: 'M_TICKET',
          },
        }),
      ),
    )

    render(
      <MemoryRouter initialEntries={['/']}>
        <AppProviders authStorage={storage}>
          <AuthAndCityProbe />
        </AppProviders>
      </MemoryRouter>,
    )

    await waitFor(() => {
      expect(screen.getByTestId('auth-status')).toHaveTextContent('authenticated')
    })
    expect(screen.getByTestId('auth-user')).toHaveTextContent('aarav@cinepulse.local')
    expect(screen.getByTestId('auth-token')).toHaveTextContent('boot-jwt-secret')
    expect(storage.getAccessToken()).toBe('boot-jwt-secret')
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it('transitions login -> logout cleanly, clears memory storage, and redirects to /login', async () => {
    const storage = new WebAuthStorage()
    let logoutCsrfHeader: string | null = null

    server.use(
      http.post('*/api/v1/users/login', () =>
        HttpResponse.json({
          accessToken: 'login-jwt-secret',
          tokenType: 'Bearer',
          expiresInSec: 900,
          csrfToken: 'login-csrf-xyz',
          user: {
            userId: 7,
            name: 'Admin User',
            email: 'admin@cinepulse.local',
            role: 'ADMIN',
            ticketMode: 'M_TICKET',
          },
        }),
      ),
      http.post('*/api/v1/users/logout', ({ request }) => {
        logoutCsrfHeader = request.headers.get('x-xsrf-token')
        return new HttpResponse(null, { status: 204 })
      }),
    )

    render(
      <MemoryRouter initialEntries={['/']}>
        <AppProviders authStorage={storage} skipBootRefresh>
          <Routes>
            <Route path="/" element={<AuthAndCityProbe />} />
            <Route path="/login" element={<p data-testid="redirected-login">Login Page</p>} />
          </Routes>
        </AppProviders>
      </MemoryRouter>,
    )

    expect(screen.getByTestId('auth-status')).toHaveTextContent('anonymous')

    await act(async () => {
      screen.getByRole('button', { name: 'Do Login' }).click()
    })

    await waitFor(() => {
      expect(screen.getByTestId('auth-status')).toHaveTextContent('authenticated')
    })
    expect(screen.getByTestId('auth-csrf')).toHaveTextContent('login-csrf-xyz')
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(sessionStorage.getItem('accessToken')).toBeNull()

    await act(async () => {
      screen.getByRole('button', { name: 'Do Logout' }).click()
    })

    await waitFor(() => {
      expect(screen.getByTestId('redirected-login')).toBeInTheDocument()
    })
    expect(logoutCsrfHeader).toBe('login-csrf-xyz')
    expect(storage.getAccessToken()).toBeNull()
    expect(storage.getCsrfToken()).toBeNull()
  })

  it('persists selected city in localStorage and discards corrupt entries safely', async () => {
    localStorage.setItem(CITY_STORAGE_KEY, '{"id": "bad-string", "broken": true}')

    render(
      <MemoryRouter initialEntries={['/']}>
        <AppProviders skipBootRefresh>
          <AuthAndCityProbe />
        </AppProviders>
      </MemoryRouter>,
    )

    expect(screen.getByTestId('city-name')).toHaveTextContent('unset')
    expect(localStorage.getItem(CITY_STORAGE_KEY)).toBeNull()

    await act(async () => {
      screen.getByRole('button', { name: 'Pick Mumbai' }).click()
    })

    expect(screen.getByTestId('city-name')).toHaveTextContent('Mumbai, Maharashtra')
    expect(JSON.parse(localStorage.getItem(CITY_STORAGE_KEY) || '{}')).toEqual({
      id: 1,
      name: 'Mumbai',
      state: 'Maharashtra',
    })
  })
})
