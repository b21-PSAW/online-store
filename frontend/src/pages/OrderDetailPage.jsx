import { useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { ApiError, apiRequest } from '../services/api.js'
import {
  failureReasonMessage,
  orderErrorMessage,
  orderStatusLabel,
  paymentStatusLabel,
  shouldPollOrder,
} from '../utils/orderDisplay.js'

const POLL_INTERVAL_MS = 2500

function statusClassName(status) {
  return `status-badge status-badge--${status.toLowerCase().replaceAll('_', '-')}`
}

function OrderDetailPage({
  sessionRestoring = false,
  sessionUnavailable = false,
  user,
}) {
  const { id } = useParams()
  const [order, setOrder] = useState(null)
  const [loading, setLoading] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')
  const [cancelMessage, setCancelMessage] = useState('')
  const [cancelling, setCancelling] = useState(false)
  const cancellingRef = useRef(false)
  const orderOperationVersion = useRef(0)

  useEffect(() => {
    if (sessionRestoring || sessionUnavailable || !user) {
      return undefined
    }

    const controller = new AbortController()
    let timerId
    let firstRequest = true

    async function pollOrder() {
      if (cancellingRef.current) {
        timerId = window.setTimeout(pollOrder, POLL_INTERVAL_MS)
        return
      }

      if (firstRequest) {
        setLoading(true)
      }

      const requestVersion = orderOperationVersion.current

      try {
        const response = await apiRequest(`/api/orders/${id}`, {
          signal: controller.signal,
        })
        if (controller.signal.aborted) {
          return
        }

        if (orderOperationVersion.current !== requestVersion) {
          timerId = window.setTimeout(pollOrder, POLL_INTERVAL_MS)
          return
        }

        setOrder(response)
        setErrorMessage('')
        if (shouldPollOrder(response)) {
          timerId = window.setTimeout(pollOrder, POLL_INTERVAL_MS)
        }
      } catch (error) {
        if (!controller.signal.aborted) {
          setErrorMessage(
            orderErrorMessage(error, 'Unable to load the order. Please try again.'),
          )
        }
      } finally {
        if (!controller.signal.aborted && firstRequest) {
          firstRequest = false
          setLoading(false)
        }
      }
    }

    pollOrder()

    return () => {
      controller.abort()
      window.clearTimeout(timerId)
    }
  }, [id, sessionRestoring, sessionUnavailable, user])

  async function cancelOrder() {
    if (cancelling) {
      return
    }

    setCancelling(true)
    cancellingRef.current = true
    orderOperationVersion.current += 1
    setCancelMessage('')

    try {
      const updatedOrder = await apiRequest(`/api/orders/${id}/cancel`, {
        method: 'POST',
      })
      setOrder(updatedOrder)
    } catch (error) {
      setCancelMessage(
        orderErrorMessage(error, 'Unable to cancel the order. Please try again.'),
      )

      if (error instanceof ApiError && error.code === 'CANCELLATION_NOT_ALLOWED') {
        try {
          const refreshedOrder = await apiRequest(`/api/orders/${id}`)
          setOrder(refreshedOrder)
        } catch {
          setErrorMessage('Unable to refresh the order. Please try again.')
        }
      }
    } finally {
      cancellingRef.current = false
      setCancelling(false)
    }
  }

  if (sessionRestoring) {
    return (
      <section>
        <p role="status">Checking session...</p>
      </section>
    )
  }

  if (sessionUnavailable && !user) {
    return (
      <section>
        <p>Your session could not be confirmed. Please try again later.</p>
      </section>
    )
  }

  if (!user) {
    return (
      <section className="empty-state">
        <p>
          <Link className="primary-button action-link" to="/login">
            Sign in to view this order <span aria-hidden="true">↗</span>
          </Link>
        </p>
      </section>
    )
  }

  return (
    <section className="order-detail-page">
      <Link className="back-link" to="/orders">← Back to orders</Link>
      {loading && <p role="status">Loading order…</p>}
      {!loading && errorMessage && (
        <p className="error-message" role="alert">
          {errorMessage}
        </p>
      )}
      {!loading && order && (
        <div className="order-detail">
          <h2>{order.productName}</h2>
          <dl className="order-summary">
            <div>
              <dt>Quantity</dt>
              <dd>{order.quantity}</dd>
            </div>
            <div>
              <dt>Unit price</dt>
              <dd>${Number(order.unitPrice).toFixed(2)}</dd>
            </div>
            <div>
              <dt>Total</dt>
              <dd>${Number(order.totalAmount).toFixed(2)}</dd>
            </div>
            <div>
              <dt>Order status</dt>
              <dd>
                <span className={statusClassName(order.status)}>
                  {orderStatusLabel(order.status)}
                </span>
              </dd>
            </div>
            <div>
              <dt>Payment status</dt>
              <dd>{paymentStatusLabel(order.paymentStatus)}</dd>
            </div>
            {order.failureReason && (
              <div>
                <dt>Failure reason</dt>
                <dd>{failureReasonMessage(order.failureReason)}</dd>
              </div>
            )}
          </dl>

          {order.cancellable && (
            <button className="outline-button" disabled={cancelling} onClick={cancelOrder} type="button">
              {cancelling ? 'Cancelling…' : 'Cancel order'}
            </button>
          )}
          {cancelMessage && (
            <p className="error-message" role="alert">
              {cancelMessage}
            </p>
          )}
        </div>
      )}
    </section>
  )
}

export default OrderDetailPage
