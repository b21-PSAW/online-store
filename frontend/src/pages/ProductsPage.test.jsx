import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useParams } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import ProductsPage from './ProductsPage.jsx'
import { ApiError, apiRequest } from '../services/api.js'

vi.mock('../services/api.js', async () => {
  const actual = await vi.importActual('../services/api.js')

  return {
    ...actual,
    apiRequest: vi.fn(),
  }
})

describe('ProductsPage', () => {
  beforeEach(() => {
    apiRequest.mockReset()
  })

  it('loads products using the backend response shape', async () => {
    apiRequest.mockResolvedValue([
      {
        id: 1,
        name: 'Wireless Mouse',
        description: 'A comfortable mouse.',
        price: 29.9,
      },
      {
        id: 2,
        name: 'USB Cable',
        description: null,
        price: 8,
      },
    ])

    renderProducts()

    expect(await screen.findByText('Wireless Mouse')).toBeInTheDocument()
    expect(screen.getByText('A comfortable mouse.')).toBeInTheDocument()
    expect(screen.getByText('$29.90')).toBeInTheDocument()
    expect(screen.getByText('No description available.')).toBeInTheDocument()
    expect(screen.getByText('$8.00')).toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/products')
  })

  it('shows the empty state when no products are available', async () => {
    apiRequest.mockResolvedValue([])

    renderProducts()

    expect(
      await screen.findByText('No products are currently available.'),
    ).toBeInTheDocument()
  })

  it('shows a clear error when products cannot be loaded', async () => {
    apiRequest.mockRejectedValue(
      new ApiError(0, 'NETWORK_ERROR', 'Unable to reach the Store service.'),
    )

    renderProducts()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Unable to connect to the Store.',
    )
  })

  it('places an order and navigates to its detail route', async () => {
    apiRequest.mockImplementation((path) => {
      if (path === '/api/products') {
        return Promise.resolve([product])
      }
      return Promise.resolve({ id: 42 })
    })

    renderProducts(customer)
    fireEvent.change(await screen.findByLabelText('Quantity for Wireless Mouse'), {
      target: { value: '3' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Place order' }))

    expect(await screen.findByText('Opened order 42')).toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/orders', {
      method: 'POST',
      body: { productId: 7, quantity: 3 },
    })
  })

  it('rejects a non-positive quantity without calling the order API', async () => {
    apiRequest.mockResolvedValue([product])

    renderProducts(customer)
    const quantity = await screen.findByLabelText('Quantity for Wireless Mouse')
    fireEvent.change(quantity, { target: { value: '0' } })
    fireEvent.submit(quantity.closest('form'))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Enter a positive whole-number quantity.',
    )
    expect(apiRequest).toHaveBeenCalledTimes(1)
  })

  it.each([
    ['INSUFFICIENT_STOCK', 'There is not enough stock'],
    ['ORDER_CONFLICT', 'Stock changed while placing the order'],
  ])('shows %s feedback from order placement', async (code, message) => {
    apiRequest.mockImplementation((path) => {
      if (path === '/api/products') {
        return Promise.resolve([product])
      }
      return Promise.reject(new ApiError(409, code, 'Backend message'))
    })

    renderProducts(customer)
    fireEvent.click(await screen.findByRole('button', { name: 'Place order' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(message)
  })
})

const customer = { id: 1, username: 'customer', email: 'customer@example.com' }
const product = {
  id: 7,
  name: 'Wireless Mouse',
  description: 'A comfortable mouse.',
  price: 29.9,
}

function renderProducts(user) {
  return render(
    <MemoryRouter initialEntries={['/products']}>
      <Routes>
        <Route path="/products" element={<ProductsPage user={user} />} />
        <Route path="/orders/:id" element={<OrderDestination />} />
      </Routes>
    </MemoryRouter>,
  )
}

function OrderDestination() {
  const { id } = useParams()
  return <p>Opened order {id}</p>
}
