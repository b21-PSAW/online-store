package comp5348.emailservice.integration;

import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class EmailNotificationListenerTests {

    private static final String STORE_TYPE_ID =
            "comp5348.store.integration.notification.EmailNotificationMessage";

    @Autowired EmailNotificationListener listener;
    @Autowired RabbitListenerEndpointRegistry registry;
    @Autowired MessageConverter jsonMessageConverter;
    @Autowired Queue emailNotificationsQueue;

    @Test
    void consumesValidNotificationAndLogsSimulatedEmail(CapturedOutput output) {
        listener.receive(validMessage());

        assertThat(output).contains("EMAIL eventId=6f9619ff-8b86-d011-b42d-00cf4fc964ff")
                .contains("orderId=42")
                .contains("to=customer@example.com")
                .contains("template=ORDER_PICKED_UP")
                .contains("subject=\"Your order #42 has been picked up\"")
                .contains("body=\"Your order is on its way.\"");
    }

    @Test
    void registeredListenerAdapterConsumesStoreJsonWithForeignTypeId(CapturedOutput output) throws Exception {
        Message message = storeMessage(validJson());
        registeredListenerAdapter().onMessage(message, mock(Channel.class));

        assertThat(output).contains("EMAIL eventId=6f9619ff-8b86-d011-b42d-00cf4fc964ff")
                .contains("to=customer@example.com");
    }

    @Test
    void rejectsUnsupportedEventWithoutRequeue() {
        EmailNotificationMessage unsupported = new EmailNotificationMessage(
                validMessage().eventId(), "OTHER_EVENT", 42L, validMessage().occurredAt(),
                validMessage().recipientEmail(), validMessage().template(),
                validMessage().subject(), validMessage().body());

        assertThatThrownBy(() -> listener.receive(unsupported))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class)
                .hasMessageContaining("unsupported eventType");
    }

    @Test
    void registeredListenerAdapterRejectsMalformedPayloadWithoutRequeue(CapturedOutput output) {
        Message malformed = storeMessage("{invalid");

        assertThatThrownBy(() -> registeredListenerAdapter().onMessage(malformed, mock(Channel.class)))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(output).contains("Rejecting malformed email notification")
                .contains("{invalid");
    }

    @Test
    void declaresMatchingDurableQueueAndUsesLocalInferredType() {
        assertThat(emailNotificationsQueue.getName()).isEqualTo("email.notifications");
        assertThat(emailNotificationsQueue.isDurable()).isTrue();
        assertThat(emailNotificationsQueue.isExclusive()).isFalse();
        assertThat(emailNotificationsQueue.isAutoDelete()).isFalse();
        assertThat(emailNotificationsQueue.getArguments()).isEmpty();

        Message message = storeMessage(validJson());
        message.getMessageProperties().setInferredArgumentType(EmailNotificationMessage.class);
        assertThat(jsonMessageConverter.fromMessage(message)).isEqualTo(validMessage());
    }

    private static EmailNotificationMessage validMessage() {
        return new EmailNotificationMessage(
                "6f9619ff-8b86-d011-b42d-00cf4fc964ff",
                "EMAIL_NOTIFICATION",
                42L,
                "2026-10-13T05:30:06Z",
                "customer@example.com",
                EmailTemplate.ORDER_PICKED_UP,
                "Your order #42 has been picked up",
                "Your order is on its way.");
    }

    private static String validJson() {
        return """
                {"eventId":"6f9619ff-8b86-d011-b42d-00cf4fc964ff","eventType":"EMAIL_NOTIFICATION",
                 "orderId":42,"occurredAt":"2026-10-13T05:30:06Z","recipientEmail":"customer@example.com",
                 "template":"ORDER_PICKED_UP","subject":"Your order #42 has been picked up",
                 "body":"Your order is on its way."}
                """;
    }

    private static Message storeMessage(String json) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", STORE_TYPE_ID);
        return new Message(json.getBytes(StandardCharsets.UTF_8), properties);
    }

    private ChannelAwareMessageListener registeredListenerAdapter() {
        AbstractMessageListenerContainer container = (AbstractMessageListenerContainer)
                registry.getListenerContainer(EmailNotificationListener.LISTENER_ID);
        assertThat(container).isNotNull();
        assertThat(container.getMessageListener()).isInstanceOf(ChannelAwareMessageListener.class);
        return (ChannelAwareMessageListener) container.getMessageListener();
    }
}
