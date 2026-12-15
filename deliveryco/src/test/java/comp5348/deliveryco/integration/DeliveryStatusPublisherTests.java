package comp5348.deliveryco.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Qualifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
class DeliveryStatusPublisherTests {

    @Autowired @Qualifier("deliveryStatusQueue") Queue statusQueue;
    @Autowired RabbitTemplate configuredTemplate;

    @Test
    void declaresDurableStatusQueue() {
        assertThat(statusQueue.getName()).isEqualTo("delivery.status");
        assertThat(statusQueue.isDurable()).isTrue();
    }

    @Test
    void configuresPersistentJsonAndPublisherConfirms() throws Exception {
        assertThat(configuredTemplate.getMessageConverter()).isInstanceOf(Jackson2JsonMessageConverter.class);
        assertThat(((CachingConnectionFactory) configuredTemplate.getConnectionFactory())
                .isSimplePublisherConfirms()).isTrue();
        DeliveryStatusMessage payload = new DeliveryStatusMessage(
                "c05dce0a-25e0-41fb-bcd5-37e738901b16", "DELIVERY_STATUS", 42L,
                "2026-10-19T00:00:00Z", 7L, "REQUEST_RECEIVED");
        var encoded = configuredTemplate.getMessageConverter().toMessage(payload, new MessageProperties());
        var json = new ObjectMapper().readTree(encoded.getBody());

        assertThat(encoded.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(json.path("eventId").asText()).isEqualTo(payload.eventId());
        assertThat(json.path("eventType").asText()).isEqualTo("DELIVERY_STATUS");
        assertThat(json.path("orderId").asLong()).isEqualTo(42L);
        assertThat(json.path("occurredAt").asText()).isEqualTo(payload.occurredAt());
        assertThat(json.path("deliveryId").asLong()).isEqualTo(7L);
        assertThat(json.path("status").asText()).isEqualTo("REQUEST_RECEIVED");
    }

    @Test
    void sendsToStatusQueueAndWaitsForBrokerConfirmation() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        when(template.invoke(any())).thenAnswer(invocation -> {
            RabbitOperations.OperationsCallback<?> callback = invocation.getArgument(0);
            return callback.doInRabbit(template);
        });
        DeliveryStatusMessage message = new DeliveryStatusMessage(
                "c05dce0a-25e0-41fb-bcd5-37e738901b16", "DELIVERY_STATUS", 42L,
                "2026-10-19T00:00:00Z", 7L, "REQUEST_RECEIVED");

        new DeliveryStatusPublisher(template).publish(message);

        verify(template).convertAndSend("", "delivery.status", message);
        verify(template).waitForConfirmsOrDie(5_000);
    }
}
