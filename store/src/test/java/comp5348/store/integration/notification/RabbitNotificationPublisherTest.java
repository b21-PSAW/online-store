package comp5348.store.integration.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class RabbitNotificationPublisherTest {

    @Autowired RabbitTemplate configuredTemplate;
    @Autowired Queue emailNotificationsQueue;

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final RabbitNotificationPublisher publisher = new RabbitNotificationPublisher(rabbitTemplate);
    private final EmailNotification email = new EmailNotification(42, "customer@example.com",
            EmailTemplate.ORDER_PICKED_UP, "Your order #42 has been picked up", "Your order is on its way.");

    @Test
    void sendsPersistentContractPayloadToEmailNotificationsQueue() throws Exception {
        publisher.send(email);

        ArgumentCaptor<EmailNotificationMessage> sent = ArgumentCaptor.forClass(EmailNotificationMessage.class);
        verify(rabbitTemplate).convertAndSend(eq(""), eq("email.notifications"), sent.capture());
        EmailNotificationMessage payload = sent.getValue();
        UUID.fromString(payload.eventId());
        assertThat(Instant.parse(payload.occurredAt())).isNotNull();

        assertThat(configuredTemplate.getMessageConverter()).isInstanceOf(Jackson2JsonMessageConverter.class);
        Message encoded = configuredTemplate.getMessageConverter()
                .toMessage(payload, new MessageProperties());
        JsonNode json = new ObjectMapper().readTree(encoded.getBody());
        assertThat(json.path("eventId").asText()).isEqualTo(payload.eventId());
        assertThat(json.path("eventType").asText()).isEqualTo("EMAIL_NOTIFICATION");
        assertThat(json.path("orderId").asLong()).isEqualTo(42);
        assertThat(json.path("occurredAt").asText()).isEqualTo(payload.occurredAt());
        assertThat(json.path("recipientEmail").asText()).isEqualTo("customer@example.com");
        assertThat(json.path("template").asText()).isEqualTo("ORDER_PICKED_UP");
        assertThat(json.path("subject").asText()).isEqualTo(email.subject());
        assertThat(json.path("body").asText()).isEqualTo(email.body());
        assertThat(encoded.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
    }

    @Test
    void declaresDurableQueue() {
        assertThat(emailNotificationsQueue.getName()).isEqualTo("email.notifications");
        assertThat(emailNotificationsQueue.isDurable()).isTrue();
    }

    @Test
    void logsPublishFailureWithoutFailingOrderFlow(CapturedOutput output) {
        doThrow(new AmqpException("broker unavailable")).when(rabbitTemplate)
                .convertAndSend(eq(""), eq("email.notifications"), any(EmailNotificationMessage.class));

        assertThatCode(() -> publisher.send(email)).doesNotThrowAnyException();
        assertThat(output).contains("Failed to publish email notification");
    }
}
