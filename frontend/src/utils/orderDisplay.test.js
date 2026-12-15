import { describe, expect, it } from 'vitest'
import {
  failureReasonMessage,
  orderStatusLabel,
  paymentStatusLabel,
  shouldPollOrder,
} from './orderDisplay.js'

describe('order display mappings', () => {
  it('provides customer-facing labels and cautious payment-timeout wording', () => {
    expect(orderStatusLabel('STOCK_RESERVED')).toBe('Stock reserved')
    expect(orderStatusLabel('PAID')).toBe('Paid / Pre-dispatch')
    expect(paymentStatusLabel('REFUND_PENDING')).toBe('Refund pending')
    expect(failureReasonMessage('PAYMENT_TIMEOUT')).toBe(
      'Payment could not be confirmed; order cancelled.',
    )
  })

  it('stops polling only for terminal states without a pending refund', () => {
    expect(shouldPollOrder({ status: 'DELIVERED', paymentStatus: 'PAID' })).toBe(false)
    expect(shouldPollOrder({ status: 'LOST', paymentStatus: 'PAID' })).toBe(false)
    expect(shouldPollOrder({ status: 'CANCELLED', paymentStatus: 'REFUNDED' })).toBe(false)
    expect(shouldPollOrder({
      status: 'CANCELLED',
      paymentStatus: 'REFUND_PENDING',
    })).toBe(true)
    expect(shouldPollOrder({ status: 'IN_TRANSIT', paymentStatus: 'PAID' })).toBe(true)
  })
})
