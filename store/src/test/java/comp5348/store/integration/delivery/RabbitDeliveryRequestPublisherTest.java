package comp5348.store.integration.delivery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest
class RabbitDeliveryRequestPublisherTest {

    @Autowired RabbitTemplate configuredTemplate;
    @Autowired Queue deliveryRequestsQueue;

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final RabbitDeliveryRequestPublisher publisher = new RabbitDeliveryRequestPublisher(rabbitTemplate);
    private final DeliveryRequest request = new DeliveryRequest(42, "customer", "customer@example.com",
            "Mechanical Keyboard", List.of(
                    new DeliveryRequest.Pickup(1, "1 George St, Sydney NSW", 5),
                    new DeliveryRequest.Pickup(2, "10 Church St, Parramatta NSW", 3)));

    @Test
    void sendsContractPayloadToDeliveryRequestsQueue() throws Exception {
        publisher.publish(request);

        ArgumentCaptor<DeliveryRequestedMessage> sent = ArgumentCaptor.forClass(DeliveryRequestedMessage.class);
        ArgumentCaptor<MessagePostProcessor> processor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(rabbitTemplate).convertAndSend(eq(""), eq("delivery.requests"), sent.capture(), processor.capture());
        DeliveryRequestedMessage payload = sent.getValue();
        UUID.fromString(payload.eventId());
        assertThat(Instant.parse(payload.occurredAt())).isNotNull();
        assertThat(payload.eventType()).isEqualTo("DELIVERY_REQUESTED");
        assertThat(payload.orderId()).isEqualTo(42);
        assertThat(payload.pickups()).containsExactlyElementsOf(request.pickups());

        assertThat(configuredTemplate.getMessageConverter()).isInstanceOf(Jackson2JsonMessageConverter.class);
        Message encoded = configuredTemplate.getMessageConverter()
                .toMessage(payload, new MessageProperties());
        assertThat(encoded.getMessageProperties().getHeaders()).containsKey("__TypeId__");
        encoded = processor.getValue().postProcessMessage(encoded);
        assertThat(encoded.getMessageProperties().getHeaders()).doesNotContainKey("__TypeId__");
        JsonNode json = new ObjectMapper().readTree(encoded.getBody());
        assertThat(json.path("eventId").asText()).isEqualTo(payload.eventId());
        assertThat(json.path("eventType").asText()).isEqualTo("DELIVERY_REQUESTED");
        assertThat(json.path("orderId").asLong()).isEqualTo(42);
        assertThat(json.path("occurredAt").asText()).isEqualTo(payload.occurredAt());
        assertThat(json.path("recipientName").asText()).isEqualTo("customer");
        assertThat(json.path("recipientEmail").asText()).isEqualTo("customer@example.com");
        assertThat(json.path("productName").asText()).isEqualTo("Mechanical Keyboard");
        assertThat(json.path("pickups").size()).isEqualTo(2);
        assertThat(json.path("pickups").get(0).path("warehouseId").asLong()).isEqualTo(1);
        assertThat(json.path("pickups").get(0).path("warehouseAddress").asText())
                .isEqualTo("1 George St, Sydney NSW");
        assertThat(json.path("pickups").get(0).path("quantity").asInt()).isEqualTo(5);
        assertThat(json.path("pickups").get(1).path("quantity").asInt()).isEqualTo(3);
        assertThat(encoded.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
    }

    @Test
    void declaresDurableQueue() {
        assertThat(deliveryRequestsQueue.getName()).isEqualTo("delivery.requests");
        assertThat(deliveryRequestsQueue.isDurable()).isTrue();
    }

    @Test
    void reusesEventIdForSameOrderButNotForDifferentOrders() {
        publisher.publish(request);
        new RabbitDeliveryRequestPublisher(rabbitTemplate).publish(request);
        publisher.publish(new DeliveryRequest(43, request.recipientName(), request.recipientEmail(),
                request.productName(), request.pickups()));

        ArgumentCaptor<DeliveryRequestedMessage> sent = ArgumentCaptor.forClass(DeliveryRequestedMessage.class);
        verify(rabbitTemplate, times(3)).convertAndSend(eq(""), eq("delivery.requests"), sent.capture(),
                any(MessagePostProcessor.class));
        assertThat(sent.getAllValues().get(0).eventId()).isEqualTo(sent.getAllValues().get(1).eventId());
        assertThat(sent.getAllValues().get(2).eventId()).isNotEqualTo(sent.getAllValues().get(0).eventId());
    }

    @Test
    void doesNotSwallowPublishFailure() {
        AmqpException failure = new AmqpException("broker unavailable");
        doThrow(failure).when(rabbitTemplate).convertAndSend(eq(""), eq("delivery.requests"),
                any(DeliveryRequestedMessage.class), any(MessagePostProcessor.class));

        assertThatThrownBy(() -> publisher.publish(request)).isSameAs(failure);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "requestMissing", "orderIdNonPositive", "recipientNameMissing", "recipientNameBlank",
            "recipientNameTooLong", "recipientEmailMissing", "recipientEmailBlank", "recipientEmailTooLong",
            "productNameMissing", "productNameBlank", "productNameTooLong", "pickupsMissing",
            "pickupsEmpty", "pickupNull", "warehouseIdNonPositive", "warehouseAddressMissing",
            "warehouseAddressBlank", "warehouseAddressTooLong", "quantityNonPositive"
    })
    void rejectsInvalidRequestBeforeSending(String scenario) {
        DeliveryRequest.Pickup first = request.pickups().get(0);
        InvalidCase invalid = switch (scenario) {
            case "requestMissing" -> new InvalidCase(null, "request");
            case "orderIdNonPositive" -> new InvalidCase(new DeliveryRequest(0, request.recipientName(),
                    request.recipientEmail(), request.productName(), request.pickups()), "orderId");
            case "recipientNameMissing" -> new InvalidCase(withTexts(null, request.recipientEmail(), request.productName()), "recipientName");
            case "recipientNameBlank" -> new InvalidCase(withTexts(" ", request.recipientEmail(), request.productName()), "recipientName");
            case "recipientNameTooLong" -> new InvalidCase(withTexts("x".repeat(256), request.recipientEmail(), request.productName()), "recipientName");
            case "recipientEmailMissing" -> new InvalidCase(withTexts(request.recipientName(), null, request.productName()), "recipientEmail");
            case "recipientEmailBlank" -> new InvalidCase(withTexts(request.recipientName(), " ", request.productName()), "recipientEmail");
            case "recipientEmailTooLong" -> new InvalidCase(withTexts(request.recipientName(), "x".repeat(256), request.productName()), "recipientEmail");
            case "productNameMissing" -> new InvalidCase(withTexts(request.recipientName(), request.recipientEmail(), null), "productName");
            case "productNameBlank" -> new InvalidCase(withTexts(request.recipientName(), request.recipientEmail(), " "), "productName");
            case "productNameTooLong" -> new InvalidCase(withTexts(request.recipientName(), request.recipientEmail(), "x".repeat(256)), "productName");
            case "pickupsMissing" -> new InvalidCase(withPickups(null), "pickups");
            case "pickupsEmpty" -> new InvalidCase(withPickups(List.of()), "pickups");
            case "pickupNull" -> new InvalidCase(withPickups(Arrays.asList(first, null)), "pickups[1]");
            case "warehouseIdNonPositive" -> new InvalidCase(withSecondPickup(new DeliveryRequest.Pickup(0, first.warehouseAddress(), 1)), "pickups[1].warehouseId");
            case "warehouseAddressMissing" -> new InvalidCase(withSecondPickup(new DeliveryRequest.Pickup(2, null, 1)), "pickups[1].warehouseAddress");
            case "warehouseAddressBlank" -> new InvalidCase(withSecondPickup(new DeliveryRequest.Pickup(2, " ", 1)), "pickups[1].warehouseAddress");
            case "warehouseAddressTooLong" -> new InvalidCase(withSecondPickup(new DeliveryRequest.Pickup(2, "x".repeat(256), 1)), "pickups[1].warehouseAddress");
            case "quantityNonPositive" -> new InvalidCase(withSecondPickup(new DeliveryRequest.Pickup(2, first.warehouseAddress(), 0)), "pickups[1].quantity");
            default -> throw new IllegalArgumentException(scenario);
        };

        assertThatThrownBy(() -> publisher.publish(invalid.request()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(invalid.field());
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    void acceptsTextAtDatabaseColumnLimit() {
        String atLimit = "x".repeat(255);
        publisher.publish(new DeliveryRequest(42, atLimit, atLimit, atLimit,
                List.of(new DeliveryRequest.Pickup(1, atLimit, 1))));

        verify(rabbitTemplate).convertAndSend(eq(""), eq("delivery.requests"),
                any(DeliveryRequestedMessage.class), any(MessagePostProcessor.class));
    }

    private DeliveryRequest withTexts(String name, String email, String product) {
        return new DeliveryRequest(request.orderId(), name, email, product, request.pickups());
    }

    private DeliveryRequest withPickups(List<DeliveryRequest.Pickup> pickups) {
        return new DeliveryRequest(request.orderId(), request.recipientName(), request.recipientEmail(),
                request.productName(), pickups);
    }

    private DeliveryRequest withSecondPickup(DeliveryRequest.Pickup pickup) {
        return withPickups(List.of(request.pickups().get(0), pickup));
    }

    private record InvalidCase(DeliveryRequest request, String field) {
    }
}
