package comp5348.store.integration.delivery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.UUID;

@Component
public class DeliveryStatusListener {

    public static final String QUEUE = "delivery.status";
    private static final Logger log = LoggerFactory.getLogger(DeliveryStatusListener.class);

    private final MessageConverter jsonMessageConverter;
    private final DeliveryStatusHandler handler;

    public DeliveryStatusListener(MessageConverter jsonMessageConverter, DeliveryStatusHandler handler) {
        this.jsonMessageConverter = jsonMessageConverter;
        this.handler = handler;
    }

    @RabbitListener(id = "deliveryStatusListener", queues = QUEUE,
            messageConverter = "rawDeliveryStatusMessageConverter")
    public void receive(Message rawMessage) {
        rawMessage.getMessageProperties().setInferredArgumentType(DeliveryStatusMessage.class);
        Object decoded;
        try {
            decoded = jsonMessageConverter.fromMessage(rawMessage);
        } catch (MessageConversionException ex) {
            log.warn("Discarding malformed delivery status: {}", ex.getMessage());
            return;
        }
        if (!(decoded instanceof DeliveryStatusMessage message)) {
            log.warn("Discarding delivery status with invalid JSON payload type");
            return;
        }

        String previousOrderId = MDC.get("orderId");
        try {
            if (message.orderId() != null && message.orderId() > 0) {
                MDC.put("orderId", message.orderId().toString());
            }
            if (!"DELIVERY_STATUS".equals(message.eventType())
                    || message.eventId() == null || message.occurredAt() == null
                    || message.orderId() == null || message.orderId() <= 0
                    || message.deliveryId() == null || message.deliveryId() <= 0
                    || message.status() == null) {
                log.warn("Discarding delivery status with missing or invalid fields");
                return;
            }

            DeliveryStage stage;
            try {
                if (!UUID.fromString(message.eventId()).toString().equalsIgnoreCase(message.eventId())
                        || !OffsetDateTime.parse(message.occurredAt()).getOffset().equals(ZoneOffset.UTC)) {
                    log.warn("Discarding delivery status with invalid event metadata");
                    return;
                }
                stage = DeliveryStage.valueOf(message.status());
            } catch (IllegalArgumentException | DateTimeParseException ex) {
                log.warn("Discarding delivery status with invalid event metadata or unknown status");
                return;
            }

            log.info("Received delivery status {}", stage);
            try {
                handler.applyDeliveryStatus(message.eventId(), message.orderId(), stage);
            } catch (DeliveryStatusHandler.UnknownOrderException ex) {
                // The handler clears its own MDC before returning or throwing.
                MDC.put("orderId", message.orderId().toString());
                log.warn("Discarding delivery status for unknown order {}", message.orderId());
            }
        } finally {
            if (previousOrderId == null) {
                MDC.remove("orderId");
            } else {
                MDC.put("orderId", previousOrderId);
            }
        }
    }
}
