import { act, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import OrderDetailPage from './OrderDetailPage.jsx'
import OrdersPage from './OrdersPage.jsx'
import { ApiError, apiRequest } from '../services/api.js'

vi.mock('../services/api.js', async () => {
  const actual = await vi.importActual('../services/api.js')

  return {
    ...actual,
    apiRequest: vi.fn(),
  }
})

const customer = { id: 1, username: 'customer', email: 'customer@example.com' }

function order(overrides = {}) {
  return {
    id: 42,
    productId: 7,
    productName: 'Wireless Mouse',
    quantity: 2,
    unitPrice: 29.9,
    totalAmount: 59.8,
    status: 'STOCK_RESERVED',
    paymentStatus: 'NONE',
    failureReason: null,
    cancellable: true,
    createdAt: '2026-10-22T01:00:00Z',
    updatedAt: '2026-10-22T01:01:00Z',
    ...overrides,
  }
}

function renderOrders(user = customer) {
  return render(
    <MemoryRouter>
      <OrdersPage user={user} />
    </MemoryRouter>,
  )
}

function renderOrderDetail(user = customer) {
  return render(
    <MemoryRouter initialEntries={['/orders/42']}>
      <Routes>
        <Route path="/orders/:id" element={<OrderDetailPage user={user} />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('customer order pages', () => {
  beforeEach(() => {
    apiRequest.mockReset()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('lists the authenticated customer orders', async () => {
    apiRequest.mockResolvedValue([
      order({ id: 42, status: 'PAID', paymentStatus: 'PAID' }),
    ])

    renderOrders()

    expect(await screen.findByText('Wireless Mouse')).toBeInTheDocument()
    expect(screen.getByText('Paid / Pre-dispatch')).toBeInTheDocument()
    expect(screen.getByText('$59.80')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View order' })).toHaveAttribute(
      'href',
      '/orders/42',
    )
    expect(apiRequest).toHaveBeenCalledWith('/api/orders', {
      signal: expect.any(AbortSignal),
    })
  })

  it('does not call protected order APIs while signed out', () => {
    const list = renderOrders(null)
    expect(
      screen.getByRole('link', { name: 'Sign in to view your orders' }),
    ).toBeInTheDocument()
    list.unmount()

    renderOrderDetail(null)
    expect(
      screen.getByRole('link', { name: 'Sign in to view this order' }),
    ).toBeInTheDocument()
    expect(apiRequest).not.toHaveBeenCalled()
  })

  it('shows order details and refund-pending representation', async () => {
    apiRequest.mockResolvedValue(
      order({
        status: 'CANCELLED',
        paymentStatus: 'REFUND_PENDING',
        failureReason: 'CUSTOMER_CANCELLED',
        cancellable: false,
      }),
    )

    renderOrderDetail()

    expect(await screen.findByText('Refund pending')).toBeInTheDocument()
    expect(screen.getByText('Cancelled')).toBeInTheDocument()
    expect(screen.getByText('Cancelled by customer.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument()
  })

  it('updates the displayed order after successful cancellation', async () => {
    apiRequest
      .mockResolvedValueOnce(order())
      .mockResolvedValueOnce(
        order({
          status: 'CANCELLED',
          failureReason: 'CUSTOMER_CANCELLED',
          cancellable: false,
        }),
      )

    renderOrderDetail()
    fireEvent.click(await screen.findByRole('button', { name: 'Cancel order' }))

    expect(await screen.findByText('Cancelled')).toBeInTheDocument()
    expect(apiRequest).toHaveBeenCalledWith('/api/orders/42/cancel', {
      method: 'POST',
    })
    expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument()
  })

  it('explains a cancellation conflict and refreshes the order', async () => {
    apiRequest
      .mockResolvedValueOnce(order())
      .mockRejectedValueOnce(
        new ApiError(
          409,
          'CANCELLATION_NOT_ALLOWED',
          'Order can no longer be cancelled.',
        ),
      )
      .mockResolvedValueOnce(
        order({ status: 'DELIVERY_REQUESTED', cancellable: false }),
      )

    renderOrderDetail()
    fireEvent.click(await screen.findByRole('button', { name: 'Cancel order' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'This order can no longer be cancelled.',
    )
    expect(screen.getByText('Delivery requested')).toBeInTheDocument()
    expect(apiRequest).toHaveBeenLastCalledWith('/api/orders/42')
  })

  it('cleans up the detail polling timer on unmount', async () => {
    vi.useFakeTimers()
    apiRequest.mockResolvedValue(order())

    const view = renderOrderDetail()
    await act(async () => {
      await Promise.resolve()
    })
    expect(apiRequest).toHaveBeenCalledTimes(1)

    view.unmount()
    act(() => vi.advanceTimersByTime(3000))

    expect(apiRequest).toHaveBeenCalledTimes(1)
  })
})
