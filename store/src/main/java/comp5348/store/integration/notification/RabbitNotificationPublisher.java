package comp5348.store.integration.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class RabbitNotificationPublisher implements NotificationPublisher {

    public static final String QUEUE = "email.notifications";
    private static final Logger log = LoggerFactory.getLogger(RabbitNotificationPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public RabbitNotificationPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void send(EmailNotification email) {
        String previousOrderId = MDC.get("orderId");
        try {
            MDC.put("orderId", Long.toString(email.orderId()));
            EmailNotificationMessage message = new EmailNotificationMessage(
                    UUID.randomUUID().toString(),
                    "EMAIL_NOTIFICATION",
                    email.orderId(),
                    Instant.now().toString(),
                    email.recipientEmail(),
                    email.template(),
                    email.subject(),
                    email.body());
            rabbitTemplate.convertAndSend("", QUEUE, message);
            log.info("Published email notification eventId={} template={}", message.eventId(), message.template());
        } catch (RuntimeException ex) {
            log.error("Failed to publish email notification", ex);
        } finally {
            if (previousOrderId == null) {
                MDC.remove("orderId");
            } else {
                MDC.put("orderId", previousOrderId);
            }
        }
    }
}
