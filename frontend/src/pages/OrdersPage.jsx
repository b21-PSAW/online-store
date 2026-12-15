import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { apiRequest } from '../services/api.js'
import { orderErrorMessage, orderStatusLabel } from '../utils/orderDisplay.js'
import ProductArtwork from '../components/ProductArtwork.jsx'

function statusClassName(status) {
  return `status-badge status-badge--${status.toLowerCase().replaceAll('_', '-')}`
}

function OrdersPage({
  sessionRestoring = false,
  sessionUnavailable = false,
  user,
}) {
  const [orders, setOrders] = useState([])
  const [loading, setLoading] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')

  useEffect(() => {
    if (sessionRestoring || sessionUnavailable || !user) {
      return undefined
    }

    const controller = new AbortController()

    async function loadOrders() {
      setLoading(true)
      setErrorMessage('')

      try {
        const response = await apiRequest('/api/orders', {
          signal: controller.signal,
        })
        if (!Array.isArray(response)) {
          throw new Error('Unexpected orders response')
        }
        setOrders(response)
      } catch (error) {
        if (!controller.signal.aborted) {
          setErrorMessage(
            orderErrorMessage(error, 'Unable to load orders. Please try again.'),
          )
        }
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false)
        }
      }
    }

    loadOrders()

    return () => controller.abort()
  }, [sessionRestoring, sessionUnavailable, user])

  if (sessionRestoring) {
    return (
      <section>
        <p className="eyebrow">YOUR ACCOUNT</p>
        <h1>My Orders</h1>
        <p role="status">Checking session...</p>
      </section>
    )
  }

  if (sessionUnavailable && !user) {
    return (
      <section>
        <p className="eyebrow">YOUR ACCOUNT</p>
        <h1>My Orders</h1>
        <p>Your session could not be confirmed. Please try again later.</p>
      </section>
    )
  }

  if (!user) {
    return (
      <section className="empty-state">
        <p className="eyebrow">YOUR ACCOUNT</p>
        <h1>My Orders</h1>
        <p>
          <Link className="primary-button action-link" to="/login">
            Sign in to view your orders <span aria-hidden="true">↗</span>
          </Link>
        </p>
      </section>
    )
  }

  return (
    <section className="orders-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">YOUR ACCOUNT</p>
          <h1>My Orders</h1>
          <p className="page-intro">Review your recent purchases and their status.</p>
        </div>
        {!loading && !errorMessage && (
          <span className="item-count">{orders.length} {orders.length === 1 ? 'ORDER' : 'ORDERS'}</span>
        )}
      </div>

      {loading && <p role="status">Loading orders…</p>}
      {!loading && errorMessage && (
        <p className="error-message" role="alert">
          {errorMessage}
        </p>
      )}
      {!loading && !errorMessage && orders.length === 0 && (
        <p>You have not placed any orders yet.</p>
      )}
      {!loading && !errorMessage && orders.length > 0 && (
        <ul className="order-list">
          {orders.map((order) => (
            <li className="order-card" key={order.id}>
              <div className="order-art" aria-hidden="true">
                <ProductArtwork productName={order.productName} />
              </div>
              <div className="order-name">
                <p className="eyebrow">ORDER #{order.id}</p>
                <h2>{order.productName}</h2>
                <p>Quantity: {order.quantity}</p>
              </div>
              <div className="order-total">
                <span>TOTAL</span>
                <strong>${Number(order.totalAmount).toFixed(2)}</strong>
              </div>
              <span className={statusClassName(order.status)}>
                {orderStatusLabel(order.status)}
              </span>
              <Link className="view-link" to={`/orders/${order.id}`}>
                View order <span aria-hidden="true">↗</span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export default OrdersPage
