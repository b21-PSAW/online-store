package comp5348.store.integration.delivery;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class RabbitDeliveryRequestPublisher implements DeliveryRequestPublisher {

    public static final String QUEUE = "delivery.requests";
    private static final String EVENT_TYPE = "DELIVERY_REQUESTED";
    private static final int MAX_TEXT_LENGTH = 255;

    private final RabbitTemplate rabbitTemplate;

    public RabbitDeliveryRequestPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void publish(DeliveryRequest request) {
        validate(request);
        DeliveryRequestedMessage message = new DeliveryRequestedMessage(
                UUID.nameUUIDFromBytes((EVENT_TYPE + ":" + request.orderId()).getBytes(StandardCharsets.UTF_8)).toString(),
                EVENT_TYPE,
                request.orderId(),
                Instant.now().toString(),
                request.recipientName(),
                request.recipientEmail(),
                request.productName(),
                request.pickups());
        rabbitTemplate.convertAndSend("", QUEUE, message, encoded -> {
            encoded.getMessageProperties().getHeaders().remove("__TypeId__");
            return encoded;
        });
    }

    private static void validate(DeliveryRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid delivery request: request is missing");
        }
        if (request.orderId() <= 0) {
            throw invalid("orderId", "must be positive");
        }
        validateText(request.recipientName(), "recipientName");
        validateText(request.recipientEmail(), "recipientEmail");
        validateText(request.productName(), "productName");
        if (request.pickups() == null || request.pickups().isEmpty()) {
            throw invalid("pickups", "must not be empty");
        }
        for (int i = 0; i < request.pickups().size(); i++) {
            DeliveryRequest.Pickup pickup = request.pickups().get(i);
            String field = "pickups[" + i + "]";
            if (pickup == null) {
                throw invalid(field, "is null");
            }
            if (pickup.warehouseId() <= 0) {
                throw invalid(field + ".warehouseId", "must be positive");
            }
            validateText(pickup.warehouseAddress(), field + ".warehouseAddress");
            if (pickup.quantity() <= 0) {
                throw invalid(field + ".quantity", "must be positive");
            }
        }
    }

    private static void validateText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw invalid(field, "must not be blank");
        }
        if (value.codePointCount(0, value.length()) > MAX_TEXT_LENGTH) {
            throw invalid(field, "exceeds " + MAX_TEXT_LENGTH + " characters");
        }
    }

    private static IllegalArgumentException invalid(String field, String reason) {
        return new IllegalArgumentException("Invalid delivery request: " + field + " " + reason);
    }
}
