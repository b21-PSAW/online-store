import { ApiError } from '../services/api.js'

const ORDER_STATUS_LABELS = {
  CREATED: 'Created',
  STOCK_RESERVED: 'Stock reserved',
  PAID: 'Paid / Pre-dispatch',
  DELIVERY_REQUESTED: 'Delivery requested',
  REQUEST_RECEIVED: 'Request received',
  PICKED_UP: 'Picked up',
  IN_TRANSIT: 'In transit',
  DELIVERED: 'Delivered',
  CANCELLED: 'Cancelled',
  LOST: 'Lost',
}

const PAYMENT_STATUS_LABELS = {
  NONE: 'Not paid',
  PAID: 'Paid',
  REFUND_PENDING: 'Refund pending',
  REFUNDED: 'Refunded',
}

const FAILURE_REASON_MESSAGES = {
  STOCK_UNAVAILABLE: 'Order cancelled because stock was unavailable.',
  PAYMENT_DECLINED: 'Payment was declined; order cancelled.',
  PAYMENT_TIMEOUT: 'Payment could not be confirmed; order cancelled.',
  CUSTOMER_CANCELLED: 'Cancelled by customer.',
  PACKAGE_LOST: 'Package reported lost.',
}

const ORDER_ERROR_MESSAGES = {
  BAD_REQUEST: 'Please enter a valid positive quantity.',
  INSUFFICIENT_STOCK: 'There is not enough stock for the requested quantity.',
  ORDER_CONFLICT: 'Stock changed while placing the order. Please try again.',
  UNAUTHENTICATED: 'Your session has expired. Please sign in again.',
  ORDER_NOT_FOUND: 'Order not found.',
  CANCELLATION_NOT_ALLOWED: 'This order can no longer be cancelled.',
  NETWORK_ERROR: 'Unable to connect to the Store. Please try again.',
}

export function orderStatusLabel(status) {
  return ORDER_STATUS_LABELS[status] ?? status
}

export function paymentStatusLabel(status) {
  return PAYMENT_STATUS_LABELS[status] ?? status
}

export function failureReasonMessage(reason) {
  return reason ? (FAILURE_REASON_MESSAGES[reason] ?? reason) : null
}

export function orderErrorMessage(error, fallback) {
  if (error instanceof ApiError) {
    return ORDER_ERROR_MESSAGES[error.code] ?? fallback
  }

  return fallback
}

export function shouldPollOrder(order) {
  if (order.status === 'DELIVERED' || order.status === 'LOST') {
    return false
  }

  if (order.status === 'CANCELLED') {
    return order.paymentStatus === 'REFUND_PENDING'
  }

  return true
}
