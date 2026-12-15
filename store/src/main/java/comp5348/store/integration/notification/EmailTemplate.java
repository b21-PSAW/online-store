package comp5348.store.integration.notification;

public enum EmailTemplate {
    ORDER_PICKED_UP,
    ORDER_IN_TRANSIT,
    ORDER_DELIVERED,
    /** Customer cancel or payment failure; body says why. */
    ORDER_CANCELLED,
    ORDER_LOST,
    REFUND_PENDING,
    REFUNDED
}
