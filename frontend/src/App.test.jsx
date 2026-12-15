import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App.jsx'
import { apiRequest } from './services/api.js'

vi.mock('./services/api.js', async () => {
  const actual = await vi.importActual('./services/api.js')

  return {
    ...actual,
    apiRequest: vi.fn(),
  }
})

function renderApp(route = '/products') {
  return render(
    <MemoryRouter initialEntries={[route]}>
      <App />
    </MemoryRouter>,
  )
}

describe('App', () => {
  beforeEach(() => {
    apiRequest.mockReset()
    apiRequest.mockImplementation(() => new Promise(() => {}))
  })

  it('renders the application shell and current page', () => {
    renderApp()

    expect(
      screen.getByRole('link', { name: 'COMP5348 Online Store' }),
    ).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Products' }),
    ).toBeInTheDocument()
  })

  it('redirects the root route to products', () => {
    renderApp('/')

    expect(
      screen.getByRole('heading', { name: 'Products' }),
    ).toBeInTheDocument()
  })

  it('navigates between pages from the shared navigation', () => {
    renderApp()

    fireEvent.click(screen.getByRole('link', { name: 'My Orders' }))
    expect(
      screen.getByRole('heading', { name: 'My Orders' }),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('link', { name: 'Login' }))
    expect(screen.getByRole('heading', { name: 'Login' })).toBeInTheDocument()
  })

  it('renders the dynamic order route without a repeated order heading', () => {
    renderApp('/orders/42')

    expect(screen.getByRole('status')).toHaveTextContent('Checking session...')
    expect(
      screen.queryByRole('heading', { name: 'Order 42' }),
    ).not.toBeInTheDocument()
  })

  it('renders the not-found page for an unknown route', () => {
    renderApp('/missing-page')

    expect(
      screen.getByRole('heading', { name: 'Page not found' }),
    ).toBeInTheDocument()
  })
})
