package comp5348.store.integration.delivery;

/**
 * Applies a delivery status update to the order.
 * <p>
 * <b>Owner: A</b> (implements). <b>Caller: C</b> — the {@code delivery.status} RabbitMQ listener parses the JSON
 * and calls this; it does not touch orders or stock itself.
 * <p>
 * A's implementation does, in one transaction: dedup by {@code eventId} ({@code processed_events}),
 * forward-only status check, stock finalisation on REQUEST_RECEIVED, LOST handling, and email via
 * {@code NotificationPublisher}.
 * <p>
 * Error contract for C's listener (no DLQ):
 * <ul>
 *   <li>returns normally → ACK (also for duplicates and stale statuses, which A ignores);</li>
 *   <li>throws {@link UnknownOrderException} → message can never succeed: log WARN and ACK, don't rethrow;</li>
 *   <li>throws anything else (e.g. DB down) → rethrow so RabbitMQ requeues it.</li>
 * </ul>
 */
public interface DeliveryStatusHandler {

    void applyDeliveryStatus(String eventId, long orderId, DeliveryStage stage);

    class UnknownOrderException extends RuntimeException {
        public UnknownOrderException(long orderId) {
            super("Unknown order " + orderId);
        }
    }
}
