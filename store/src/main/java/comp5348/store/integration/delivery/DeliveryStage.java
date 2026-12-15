package comp5348.store.integration.delivery;

/** Stages DeliveryCo reports to the Store (the {@code status} field of a DELIVERY_STATUS message). */
public enum DeliveryStage {
    REQUEST_RECEIVED,
    PICKED_UP,
    IN_TRANSIT,
    DELIVERED,
    LOST
}
