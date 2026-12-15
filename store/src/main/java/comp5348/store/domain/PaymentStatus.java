package comp5348.store.domain;

/** Tracked separately from {@link OrderStatus} so a cancelled order can still show a pending refund. */
public enum PaymentStatus {
    NONE,
    PAID,
    REFUND_PENDING,
    REFUNDED
}
