package comp5348.deliveryco.integration;

public record DeliveryStatusMessage(
        String eventId,
        String eventType,
        Long orderId,
        String occurredAt,
        Long deliveryId,
        String status) {
}
