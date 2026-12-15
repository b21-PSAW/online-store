import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App.jsx'
import { ApiError, apiRequest } from './services/api.js'

vi.mock('./services/api.js', async () => {
  const actual = await vi.importActual('./services/api.js')

  return {
    ...actual,
    apiRequest: vi.fn(),
  }
})

const customer = {
  id: 1,
  username: 'customer',
  email: 'customer@example.com',
}

function renderApp(route = '/login') {
  return render(
    <MemoryRouter initialEntries={[route]}>
      <App />
    </MemoryRouter>,
  )
}

function mockRequests(overrides = {}) {
  apiRequest.mockImplementation((path) => {
    if (path in overrides) {
      const result = overrides[path]
      return result instanceof Error ? Promise.reject(result) : Promise.resolve(result)
    }

    if (path === '/api/auth/me') {
      return Promise.reject(
        new ApiError(401, 'UNAUTHENTICATED', 'Authentication required.'),
      )
    }

    if (path === '/api/products') {
      return Promise.resolve([])
    }

    return Promise.resolve(undefined)
  })
}

describe('authentication integration', () => {
  beforeEach(() => {
    apiRequest.mockReset()
  })

  it('logs in successfully and displays the authenticated navigation', async () => {
    mockRequests({ '/api/auth/login': { user: customer } })
    renderApp()

    fireEvent.change(screen.getByLabelText('Username'), {
      target: { value: 'customer' },
    })
    fireEvent.change(screen.getByLabelText('Password'), {
      target: { value: 'COMP5348' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByText('Signed in as customer')).toBeInTheDocument()
    expect(
      await screen.findByRole('heading', { name: 'Products' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Logout' })).toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/auth/login', {
      method: 'POST',
      body: { username: 'customer', password: 'COMP5348' },
    })
  })

  it('shows the approved invalid-credentials error', async () => {
    mockRequests({
      '/api/auth/login': new ApiError(
        401,
        'INVALID_CREDENTIALS',
        'Invalid username or password.',
      ),
    })
    renderApp()

    fireEvent.change(screen.getByLabelText('Username'), {
      target: { value: 'customer' },
    })
    fireEvent.change(screen.getByLabelText('Password'), {
      target: { value: 'wrong' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Invalid username or password.',
    )
    expect(screen.getByRole('heading', { name: 'Login' })).toBeInTheDocument()
  })

  it('restores an authenticated session on startup', async () => {
    mockRequests({ '/api/auth/me': { user: customer } })
    renderApp('/products')

    expect(await screen.findByText('Signed in as customer')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Login' })).not.toBeInTheDocument()
  })

  it('shows session checking instead of a signed-out order prompt while restoration is pending', () => {
    apiRequest.mockImplementation(() => new Promise(() => {}))
    renderApp('/orders')

    expect(screen.getByText('Checking session...')).toBeInTheDocument()
    expect(
      screen.queryByRole('link', { name: 'Sign in to view your orders' }),
    ).not.toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/auth/me')
  })

  it('loads the order page after restoring an authenticated session', async () => {
    mockRequests({
      '/api/auth/me': { user: customer },
      '/api/orders': [],
    })
    renderApp('/orders')

    expect(
      await screen.findByText('You have not placed any orders yet.'),
    ).toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/orders', {
      signal: expect.any(AbortSignal),
    })
  })

  it('shows the order sign-in prompt after session restoration returns 401', async () => {
    mockRequests()
    renderApp('/orders')

    expect(
      await screen.findByRole('link', { name: 'Sign in to view your orders' }),
    ).toBeInTheDocument()
    expect(screen.queryByText('Checking session...')).not.toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledTimes(1)
  })

  it('treats a 401 session response as a normal logged-out state', async () => {
    mockRequests()
    renderApp('/products')

    await waitFor(() => {
      expect(apiRequest).toHaveBeenCalledWith('/api/auth/me')
    })
    expect(screen.getByRole('link', { name: 'Login' })).toBeInTheDocument()
    expect(screen.queryByText(/Unable to check your session/)).not.toBeInTheDocument()
  })

  it('shows a connection notice when session restoration fails', async () => {
    mockRequests({
      '/api/auth/me': new ApiError(
        0,
        'NETWORK_ERROR',
        'Unable to reach the Store service.',
      ),
    })
    renderApp('/products')

    expect(await screen.findByText(/Unable to check your session/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Login' })).toBeInTheDocument()
  })

  it('does not treat a session-check network failure as confirmed logout on order pages', async () => {
    mockRequests({
      '/api/auth/me': new ApiError(
        0,
        'NETWORK_ERROR',
        'Unable to reach the Store service.',
      ),
    })
    renderApp('/orders')

    expect(await screen.findByText(/Unable to check your session/)).toBeInTheDocument()
    expect(
      screen.getByText('Your session could not be confirmed. Please try again later.'),
    ).toBeInTheDocument()
    expect(
      screen.queryByRole('link', { name: 'Sign in to view your orders' }),
    ).not.toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledTimes(1)
  })

  it('logs out only after the logout request succeeds', async () => {
    mockRequests({ '/api/auth/me': { user: customer } })
    renderApp('/products')

    fireEvent.click(await screen.findByRole('button', { name: 'Logout' }))

    expect(await screen.findByRole('link', { name: 'Login' })).toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/auth/logout', {
      method: 'POST',
    })
    expect(screen.queryByText('Signed in as customer')).not.toBeInTheDocument()
  })
})
