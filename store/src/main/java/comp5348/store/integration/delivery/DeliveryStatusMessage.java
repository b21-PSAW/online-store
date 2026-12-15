package comp5348.store.integration.delivery;

/** DeliveryCo's DELIVERY_STATUS payload, defined locally to the Store. */
public record DeliveryStatusMessage(
        String eventId,
        String eventType,
        Long orderId,
        String occurredAt,
        Long deliveryId,
        String status) {
}
