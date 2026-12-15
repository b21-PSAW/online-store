package comp5348.deliveryco.domain;

/** Each of these is reported back to the Store. LOST can happen at any stage (configurable probability). */
public enum DeliveryStatus {
    REQUEST_RECEIVED,
    PICKED_UP,
    IN_TRANSIT,
    DELIVERED,
    LOST
}
