package comp5348.deliveryco.integration;

import comp5348.deliveryco.domain.Delivery;
import comp5348.deliveryco.domain.Pickup;
import comp5348.deliveryco.repository.DeliveryRepository;
import org.springframework.amqp.core.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

@Component
public class DeliveryRequestListener {

    private static final Logger log = LoggerFactory.getLogger(DeliveryRequestListener.class);
    private static final int MAX_TEXT_LENGTH = 255;

    private final DeliveryRepository deliveries;
    private final MessageConverter jsonMessageConverter;

    public DeliveryRequestListener(DeliveryRepository deliveries, MessageConverter jsonMessageConverter) {
        this.deliveries = deliveries;
        this.jsonMessageConverter = jsonMessageConverter;
    }

    @RabbitListener(id = "deliveryRequestListener", queues = RabbitMessagingConfig.DELIVERY_REQUESTS,
            messageConverter = "rawDeliveryRequestMessageConverter")
    @Transactional
    public void receive(Message rawMessage) {
        rawMessage.getMessageProperties().setInferredArgumentType(DeliveryRequestedMessage.class);
        Object decoded;
        try {
            decoded = jsonMessageConverter.fromMessage(rawMessage);
        } catch (MessageConversionException ex) {
            log.warn("Discarding malformed delivery request", ex);
            return;
        }
        if (!(decoded instanceof DeliveryRequestedMessage message)) {
            log.warn("Discarding delivery request: JSON payload is not a DeliveryRequestedMessage");
            return;
        }
        onMessage(message);
    }

    public void onMessage(DeliveryRequestedMessage message) {
        if (message == null) {
            log.warn("Discarding delivery request: payload is null");
            return;
        }
        if (message.orderId() == null) {
            log.warn("Discarding delivery request: orderId is missing");
            return;
        }
        if (message.orderId() <= 0) {
            log.warn("Discarding delivery request: orderId must be positive");
            return;
        }

        long orderId = message.orderId();
        if (!"DELIVERY_REQUESTED".equals(message.eventType())) {
            warnInvalid(orderId, "eventType must be DELIVERY_REQUESTED");
            return;
        }
        if (message.eventId() == null) {
            warnInvalid(orderId, "eventId is missing");
            return;
        }
        if (message.occurredAt() == null) {
            warnInvalid(orderId, "occurredAt is missing");
            return;
        }
        if (missingOrBlank(message.productName(), "productName", orderId)) {
            return;
        }

        try {
            UUID.fromString(message.eventId());
        } catch (IllegalArgumentException ex) {
            warnInvalid(orderId, "eventId is not a UUID");
            return;
        }
        OffsetDateTime occurredAt;
        try {
            occurredAt = OffsetDateTime.parse(message.occurredAt());
        } catch (DateTimeParseException ex) {
            warnInvalid(orderId, "occurredAt is not a valid timestamp");
            return;
        }
        if (!occurredAt.getOffset().equals(ZoneOffset.UTC)) {
            warnInvalid(orderId, "occurredAt is not UTC");
            return;
        }

        if (deliveries.findByOrderId(orderId).isPresent()) {
            log.info("Duplicate delivery request ignored for order {}", orderId);
            return;
        }

        if (missingOrBlank(message.recipientName(), "recipientName", orderId)
                || missingOrBlank(message.recipientEmail(), "recipientEmail", orderId)) {
            return;
        }
        if (message.pickups() == null) {
            warnInvalid(orderId, "pickups is missing");
            return;
        }
        if (message.pickups().isEmpty()) {
            warnInvalid(orderId, "pickups is empty");
            return;
        }

        if (exceedsColumnLength(message.recipientName(), "recipientName", orderId)
                || exceedsColumnLength(message.recipientEmail(), "recipientEmail", orderId)
                || exceedsColumnLength(message.productName(), "productName", orderId)) {
            return;
        }
        for (int i = 0; i < message.pickups().size(); i++) {
            DeliveryRequestedMessage.Pickup pickup = message.pickups().get(i);
            String field = "pickups[" + i + "]";
            if (pickup == null) {
                warnInvalid(orderId, field + " is null");
                return;
            }
            if (pickup.warehouseId() == null) {
                warnInvalid(orderId, field + ".warehouseId is missing");
                return;
            }
            if (pickup.warehouseId() <= 0) {
                warnInvalid(orderId, field + ".warehouseId must be positive");
                return;
            }
            if (missingOrBlank(pickup.warehouseAddress(), field + ".warehouseAddress", orderId)) {
                return;
            }
            if (pickup.quantity() == null) {
                warnInvalid(orderId, field + ".quantity is missing");
                return;
            }
            if (pickup.quantity() <= 0) {
                warnInvalid(orderId, field + ".quantity must be positive");
                return;
            }
            if (exceedsColumnLength(pickup.warehouseAddress(), field + ".warehouseAddress", orderId)) {
                return;
            }
        }

        List<Pickup> pickups = message.pickups().stream()
                .map(p -> new Pickup(p.warehouseId(), p.warehouseAddress(), p.quantity()))
                .toList();
        deliveries.saveAndFlush(new Delivery(orderId, message.recipientName(), message.recipientEmail(),
                message.productName(), pickups));
        log.info("Delivery request stored for order {} with {} pickup(s)", orderId, pickups.size());
    }

    private static boolean missingOrBlank(String value, String field, long orderId) {
        if (value == null) {
            warnInvalid(orderId, field + " is missing");
            return true;
        }
        if (value.isBlank()) {
            warnInvalid(orderId, field + " is blank");
            return true;
        }
        return false;
    }

    private static void warnInvalid(long orderId, String reason) {
        log.warn("Discarding delivery request for order {}: {}", orderId, reason);
    }

    private static boolean exceedsColumnLength(String value, String field, long orderId) {
        int length = value.codePointCount(0, value.length());
        if (length <= MAX_TEXT_LENGTH) {
            return false;
        }
        log.warn("Discarding delivery request for order {}: {} length {} exceeds {}",
                orderId, field, length, MAX_TEXT_LENGTH);
        return true;
    }
}
