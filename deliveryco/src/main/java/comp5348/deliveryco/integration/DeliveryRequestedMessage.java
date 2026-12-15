package comp5348.deliveryco.integration;

import java.util.List;

/** The Store's delivery.requests payload, kept local to DeliveryCo. */
public record DeliveryRequestedMessage(
        String eventId,
        String eventType,
        Long orderId,
        String occurredAt,
        String recipientName,
        String recipientEmail,
        String productName,
        List<Pickup> pickups) {

    public record Pickup(Long warehouseId, String warehouseAddress, Integer quantity) {
    }
}
