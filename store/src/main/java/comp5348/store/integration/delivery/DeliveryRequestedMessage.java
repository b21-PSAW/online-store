package comp5348.store.integration.delivery;

import java.util.List;

/** JSON payload sent to DeliveryCo; the Store-side caller supplies the order details. */
public record DeliveryRequestedMessage(
        String eventId,
        String eventType,
        long orderId,
        String occurredAt,
        String recipientName,
        String recipientEmail,
        String productName,
        List<DeliveryRequest.Pickup> pickups) {
}
