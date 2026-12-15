package comp5348.store.domain;

/**
 * Order lifecycle. Happy path runs top to bottom; CANCELLED and LOST are terminal alternatives.
 * Customer cancellation is only allowed while the order is at or before PAID.
 */
public enum OrderStatus {
    CREATED,
    STOCK_RESERVED,
    PAID,
    DELIVERY_REQUESTED,
    REQUEST_RECEIVED,
    PICKED_UP,
    IN_TRANSIT,
    DELIVERED,
    CANCELLED,
    LOST
}
