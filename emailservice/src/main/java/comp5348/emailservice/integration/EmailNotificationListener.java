package comp5348.emailservice.integration;

import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.support.ListenerExecutionFailedException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

@Component
public class EmailNotificationListener {

    public static final String LISTENER_ID = "emailNotificationListener";
    private static final Logger log = LoggerFactory.getLogger(EmailNotificationListener.class);

    @RabbitListener(id = LISTENER_ID, queues = RabbitMessagingConfig.EMAIL_NOTIFICATIONS,
            errorHandler = "emailNotificationErrorHandler")
    public void receive(EmailNotificationMessage message) {
        String rejectionReason = validate(message);
        if (rejectionReason != null) {
            log.warn("Rejecting email notification: {} payload={}", rejectionReason, message);
            throw new AmqpRejectAndDontRequeueException(rejectionReason);
        }

        String previousOrderId = MDC.get("orderId");
        try {
            MDC.put("orderId", Long.toString(message.orderId()));
            log.info("EMAIL eventId={} orderId={} to={} template={} subject=\"{}\" body=\"{}\"",
                    message.eventId(), message.orderId(), message.recipientEmail(), message.template(),
                    message.subject(), message.body());
        } finally {
            if (previousOrderId == null) {
                MDC.remove("orderId");
            } else {
                MDC.put("orderId", previousOrderId);
            }
        }
    }

    private static String validate(EmailNotificationMessage message) {
        if (message == null) {
            return "payload is missing";
        }
        if (!"EMAIL_NOTIFICATION".equals(message.eventType())) {
            return "unsupported eventType";
        }
        if (message.eventId() == null || message.eventId().isBlank()) {
            return "eventId is missing";
        }
        try {
            UUID.fromString(message.eventId());
        } catch (IllegalArgumentException ex) {
            return "eventId is not a UUID";
        }
        if (message.orderId() <= 0) {
            return "orderId must be positive";
        }
        if (message.occurredAt() == null) {
            return "occurredAt is missing";
        }
        try {
            Instant.parse(message.occurredAt());
        } catch (DateTimeParseException ex) {
            return "occurredAt is not an ISO-8601 UTC instant";
        }
        if (message.recipientEmail() == null || message.recipientEmail().isBlank()) {
            return "recipientEmail is missing";
        }
        if (message.template() == null) {
            return "template is missing";
        }
        if (message.subject() == null || message.subject().isBlank()) {
            return "subject is missing";
        }
        if (message.body() == null || message.body().isBlank()) {
            return "body is missing";
        }
        return null;
    }

    static Object rejectConversionFailure(Message rawMessage, Channel channel,
            org.springframework.messaging.Message<?> convertedMessage, ListenerExecutionFailedException exception) {
        String rawPayload = new String(rawMessage.getBody(), StandardCharsets.UTF_8);
        log.warn("Rejecting malformed email notification rawPayload={}", rawPayload, exception);
        throw new AmqpRejectAndDontRequeueException("Invalid email notification", exception);
    }
}
