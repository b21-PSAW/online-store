package comp5348.store.integration.payment;

public enum PaymentOutcome {
    /** Money moved (or had already moved for this idempotency key). */
    COMPLETED,
    /** Bank answered and refused, e.g. INSUFFICIENT_FUNDS. Final — do not retry. */
    DECLINED,
    /** No answer after all retries (timeout / connection refused). Treat as F2 (payment) or keep REFUND_PENDING (refund). */
    UNAVAILABLE
}
