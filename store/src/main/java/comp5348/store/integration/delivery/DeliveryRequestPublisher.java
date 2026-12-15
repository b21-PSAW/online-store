package comp5348.store.integration.delivery;

/**
 * Sends a delivery request to DeliveryCo (queue {@code delivery.requests}).
 * <p>
 * <b>Owner: C</b> (implements). <b>Caller: A</b>, only after A has won the conditional update
 * {@code PAID → DELIVERY_REQUESTED}.
 * <p>
 * The implementation adds the common message fields ({@code eventId} = new UUID, {@code eventType} =
 * DELIVERY_REQUESTED, {@code occurredAt}) and serialises to the JSON in integration-contracts.md.
 * It must <b>throw</b> if the message could not be handed to RabbitMQ, so A can revert the status to PAID.
 */
public interface DeliveryRequestPublisher {

    void publish(DeliveryRequest request);
}
