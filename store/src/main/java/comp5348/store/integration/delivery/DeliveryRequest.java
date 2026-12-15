package comp5348.store.integration.delivery;

import java.util.List;

/**
 * Everything DeliveryCo needs, prepared by A (warehouse allocation stays in A).
 * Maps 1:1 to the DELIVERY_REQUESTED JSON payload.
 */
public record DeliveryRequest(
        long orderId,
        String recipientName,
        String recipientEmail,
        String productName,
        List<Pickup> pickups) {

    /** One warehouse to collect from (from {@code order_allocations}). */
    public record Pickup(long warehouseId, String warehouseAddress, int quantity) {
    }
}
