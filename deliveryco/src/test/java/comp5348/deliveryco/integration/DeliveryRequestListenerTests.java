package comp5348.deliveryco.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import comp5348.deliveryco.domain.Delivery;
import comp5348.deliveryco.domain.DeliveryStatus;
import comp5348.deliveryco.repository.DeliveryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class DeliveryRequestListenerTests {

    @Autowired DeliveryRequestListener listener;
    @Autowired DeliveryRepository deliveries;
    @Autowired Queue deliveryRequestsQueue;
    @Autowired MessageConverter jsonMessageConverter;
    @Autowired RabbitListenerEndpointRegistry registry;
    @Autowired ObjectMapper objectMapper;

    @Test
    @Transactional
    void storesOneDeliveryWithAllWarehousePickups() {
        listener.onMessage(request(901L));

        Delivery saved = deliveries.findByOrderId(901L).orElseThrow();
        assertThat(saved.getRecipientName()).isEqualTo("customer");
        assertThat(saved.getRecipientEmail()).isEqualTo("customer@example.com");
        assertThat(saved.getProductName()).isEqualTo("Mechanical Keyboard");
        assertThat(saved.getStatus()).isEqualTo(DeliveryStatus.REQUEST_RECEIVED);
        assertThat(saved.getPickups()).hasSize(2);
        assertThat(saved.getPickups()).extracting(p -> p.getWarehouseId())
                .containsExactly(1L, 2L);
        assertThat(saved.getPickups()).extracting(p -> p.getQuantity())
                .containsExactly(5, 3);
    }

    @Test
    @Transactional
    void duplicateOrderDoesNotCreateOrChangeDelivery() {
        listener.onMessage(request(902L));
        listener.onMessage(new DeliveryRequestedMessage(UUID.randomUUID().toString(), "DELIVERY_REQUESTED", 902L,
                "2026-10-18T12:01:00Z", "other", "other@example.com", "Other product", List.of(
                        new DeliveryRequestedMessage.Pickup(3L, "Other warehouse", 1))));

        assertThat(deliveries.count()).isEqualTo(1);
        Delivery saved = deliveries.findByOrderId(902L).orElseThrow();
        assertThat(saved.getProductName()).isEqualTo("Mechanical Keyboard");
        assertThat(saved.getPickups()).hasSize(2);
    }

    @Test
    @Transactional
    void invalidRequestIsDiscarded() {
        listener.onMessage(new DeliveryRequestedMessage(UUID.randomUUID().toString(), "DELIVERY_REQUESTED", 903L,
                "2026-10-18T12:00:00Z", "customer", "customer@example.com", "Mechanical Keyboard",
                List.of(new DeliveryRequestedMessage.Pickup(1L, "Warehouse", 0))));

        assertThat(deliveries.findByOrderId(903L)).isEmpty();
    }

    @Test
    void databaseFailurePropagatesForRetry() {
        DeliveryRepository unavailable = mock(DeliveryRepository.class);
        when(unavailable.findByOrderId(anyLong())).thenThrow(new DataAccessResourceFailureException("offline"));

        assertThatThrownBy(() -> new DeliveryRequestListener(unavailable, jsonMessageConverter).onMessage(request(904L)))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void malformedJsonIsDiscardedBeforeDatabaseAccess() {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        Message malformed = new Message("{invalid".getBytes(java.nio.charset.StandardCharsets.UTF_8), properties);

        listener.receive(malformed);

        assertThat(deliveries.count()).isZero();
    }

    @Test
    @Transactional
    void missingOrInvalidContractFieldsAreDiscarded() {
        DeliveryRequestedMessage valid = request(907L);
        List<DeliveryRequestedMessage> invalid = List.of(
                new DeliveryRequestedMessage(null, valid.eventType(), valid.orderId(), valid.occurredAt(),
                        valid.recipientName(), valid.recipientEmail(), valid.productName(), valid.pickups()),
                new DeliveryRequestedMessage("not-a-uuid", valid.eventType(), valid.orderId(), valid.occurredAt(),
                        valid.recipientName(), valid.recipientEmail(), valid.productName(), valid.pickups()),
                new DeliveryRequestedMessage(valid.eventId(), valid.eventType(), valid.orderId(), null,
                        valid.recipientName(), valid.recipientEmail(), valid.productName(), valid.pickups()),
                new DeliveryRequestedMessage(valid.eventId(), valid.eventType(), valid.orderId(), "not-a-time",
                        valid.recipientName(), valid.recipientEmail(), valid.productName(), valid.pickups()),
                new DeliveryRequestedMessage(valid.eventId(), valid.eventType(), valid.orderId(),
                        "2026-10-18T12:00:00+01:00", valid.recipientName(), valid.recipientEmail(),
                        valid.productName(), valid.pickups()),
                new DeliveryRequestedMessage(valid.eventId(), valid.eventType(), valid.orderId(), valid.occurredAt(),
                        valid.recipientName(), valid.recipientEmail(), null, valid.pickups()),
                new DeliveryRequestedMessage(valid.eventId(), valid.eventType(), valid.orderId(), valid.occurredAt(),
                        valid.recipientName(), valid.recipientEmail(), " ", valid.pickups()));

        for (DeliveryRequestedMessage payload : invalid) {
            listener.receive(jsonMessageConverter.toMessage(payload, new MessageProperties()));
        }

        assertThat(deliveries.findByOrderId(907L)).isEmpty();
    }

    @Test
    @Transactional
    void receivesStoreJsonWithForeignTypeHeader() {
        Message message = jsonMessageConverter.toMessage(request(906L), new MessageProperties());
        message.getMessageProperties().getHeaders().put("__TypeId__",
                "comp5348.store.integration.delivery.DeliveryRequestedMessage");

        listener.receive(message);

        assertThat(deliveries.findByOrderId(906L)).isPresent();
    }

    @Test
    @Transactional
    void adapterReceivesStoreJsonWithForeignTypeHeader() throws Exception {
        Message message = jsonMessageConverter.toMessage(request(908L), new MessageProperties());
        message.getMessageProperties().setHeader("__TypeId__",
                "comp5348.store.integration.delivery.DeliveryRequestedMessage");

        dispatch(message);

        assertThat(deliveries.findByOrderId(908L)).isPresent();
        assertThat(deliveries.findByOrderId(908L).orElseThrow().getProductName())
                .isEqualTo("Mechanical Keyboard");
    }

    @Test
    @Transactional
    void adapterReceivesJsonWithoutTypeHeader() throws Exception {
        Message message = jsonMessageConverter.toMessage(request(909L), new MessageProperties());
        message.getMessageProperties().getHeaders().remove("__TypeId__");

        dispatch(message);

        assertThat(deliveries.findByOrderId(909L)).isPresent();
    }

    @Test
    void adapterPassesMalformedJsonToReceive(CapturedOutput output) throws Exception {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);

        dispatch(new Message("{invalid".getBytes(StandardCharsets.UTF_8), properties));

        assertThat(deliveries.count()).isZero();
        assertThat(output.getOut()).contains("Discarding malformed delivery request");
    }

    @Test
    void unexpectedDecodedTypeIsDiscarded(CapturedOutput output) {
        DeliveryRepository repository = mock(DeliveryRepository.class);
        MessageConverter converter = mock(MessageConverter.class);
        when(converter.fromMessage(any(Message.class))).thenReturn("unexpected");

        new DeliveryRequestListener(repository, converter)
                .receive(new Message("{}".getBytes(StandardCharsets.UTF_8), new MessageProperties()));

        assertThat(output.getOut()).contains("JSON payload is not a DeliveryRequestedMessage");
        verifyNoInteractions(repository);
    }

    @Test
    void nullPayloadHasSpecificWarning(CapturedOutput output) {
        listener.onMessage(null);

        assertThat(output.getOut()).contains("payload is null");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "orderIdMissing", "orderIdNonPositive", "eventType", "eventIdMissing", "eventIdInvalid",
            "occurredAtMissing", "occurredAtInvalid", "occurredAtNonUtc", "productNameMissing",
            "productNameBlank", "recipientNameMissing", "recipientNameBlank", "recipientEmailMissing",
            "recipientEmailBlank", "pickupsMissing", "pickupsEmpty", "pickupNull",
            "warehouseIdMissing", "warehouseIdNonPositive", "warehouseAddressMissing",
            "warehouseAddressBlank", "quantityMissing", "quantityNonPositive"
    })
    @Transactional
    void existingInvalidFieldsHaveSpecificWarnings(String scenario, CapturedOutput output) throws Exception {
        ObjectNode body = objectMapper.valueToTree(request(912L));
        ObjectNode pickup = (ObjectNode) body.withArray("pickups").get(1);
        String expected;
        switch (scenario) {
            case "orderIdMissing" -> { body.putNull("orderId"); expected = "orderId is missing"; }
            case "orderIdNonPositive" -> { body.put("orderId", 0); expected = "orderId must be positive"; }
            case "eventType" -> { body.put("eventType", "OTHER"); expected = "eventType must be DELIVERY_REQUESTED"; }
            case "eventIdMissing" -> { body.putNull("eventId"); expected = "eventId is missing"; }
            case "eventIdInvalid" -> { body.put("eventId", "bad-id"); expected = "eventId is not a UUID"; }
            case "occurredAtMissing" -> { body.putNull("occurredAt"); expected = "occurredAt is missing"; }
            case "occurredAtInvalid" -> { body.put("occurredAt", "bad-time"); expected = "occurredAt is not a valid timestamp"; }
            case "occurredAtNonUtc" -> { body.put("occurredAt", "2026-10-18T12:00:00+01:00"); expected = "occurredAt is not UTC"; }
            case "productNameMissing" -> { body.putNull("productName"); expected = "productName is missing"; }
            case "productNameBlank" -> { body.put("productName", " "); expected = "productName is blank"; }
            case "recipientNameMissing" -> { body.putNull("recipientName"); expected = "recipientName is missing"; }
            case "recipientNameBlank" -> { body.put("recipientName", " "); expected = "recipientName is blank"; }
            case "recipientEmailMissing" -> { body.putNull("recipientEmail"); expected = "recipientEmail is missing"; }
            case "recipientEmailBlank" -> { body.put("recipientEmail", " "); expected = "recipientEmail is blank"; }
            case "pickupsMissing" -> { body.putNull("pickups"); expected = "pickups is missing"; }
            case "pickupsEmpty" -> { body.putArray("pickups"); expected = "pickups is empty"; }
            case "pickupNull" -> { body.withArray("pickups").set(1, NullNode.getInstance()); expected = "pickups[1] is null"; }
            case "warehouseIdMissing" -> { pickup.putNull("warehouseId"); expected = "pickups[1].warehouseId is missing"; }
            case "warehouseIdNonPositive" -> { pickup.put("warehouseId", 0); expected = "pickups[1].warehouseId must be positive"; }
            case "warehouseAddressMissing" -> { pickup.putNull("warehouseAddress"); expected = "pickups[1].warehouseAddress is missing"; }
            case "warehouseAddressBlank" -> { pickup.put("warehouseAddress", " "); expected = "pickups[1].warehouseAddress is blank"; }
            case "quantityMissing" -> { pickup.putNull("quantity"); expected = "pickups[1].quantity is missing"; }
            case "quantityNonPositive" -> { pickup.put("quantity", 0); expected = "pickups[1].quantity must be positive"; }
            default -> throw new IllegalArgumentException(scenario);
        }

        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        dispatch(new Message(body.toString().getBytes(StandardCharsets.UTF_8), properties));

        assertThat(deliveries.findByOrderId(912L)).isEmpty();
        assertThat(output.getOut()).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"recipientName", "recipientEmail", "productName", "pickups[1].warehouseAddress"})
    @Transactional
    void rejectsTextLongerThanDatabaseColumn(String field, CapturedOutput output) throws Exception {
        DeliveryRequestedMessage valid = request(910L);
        String tooLong = "x".repeat(256);
        DeliveryRequestedMessage invalid = switch (field) {
            case "recipientName" -> new DeliveryRequestedMessage(valid.eventId(), valid.eventType(),
                    valid.orderId(), valid.occurredAt(), tooLong, valid.recipientEmail(),
                    valid.productName(), valid.pickups());
            case "recipientEmail" -> new DeliveryRequestedMessage(valid.eventId(), valid.eventType(),
                    valid.orderId(), valid.occurredAt(), valid.recipientName(), tooLong,
                    valid.productName(), valid.pickups());
            case "productName" -> new DeliveryRequestedMessage(valid.eventId(), valid.eventType(),
                    valid.orderId(), valid.occurredAt(), valid.recipientName(), valid.recipientEmail(),
                    tooLong, valid.pickups());
            default -> new DeliveryRequestedMessage(valid.eventId(), valid.eventType(), valid.orderId(),
                    valid.occurredAt(), valid.recipientName(), valid.recipientEmail(), valid.productName(),
                    List.of(valid.pickups().get(0), new DeliveryRequestedMessage.Pickup(2L, tooLong, 3)));
        };

        dispatch(jsonMessageConverter.toMessage(invalid, new MessageProperties()));

        assertThat(deliveries.findByOrderId(910L)).isEmpty();
        assertThat(output.getOut()).contains("order 910", field, "length 256 exceeds 255");
    }

    @Test
    @Transactional
    void acceptsTextAtDatabaseColumnLimit() throws Exception {
        String atLimit = "x".repeat(255);
        DeliveryRequestedMessage valid = request(911L);
        DeliveryRequestedMessage atLimitRequest = new DeliveryRequestedMessage(valid.eventId(),
                valid.eventType(), valid.orderId(), valid.occurredAt(), atLimit, atLimit, atLimit,
                List.of(new DeliveryRequestedMessage.Pickup(1L, atLimit, 5)));

        dispatch(jsonMessageConverter.toMessage(atLimitRequest, new MessageProperties()));

        assertThat(deliveries.findByOrderId(911L)).isPresent();
    }

    @Test
    void usesDurableQueueAndReadsStoreJsonIntoLocalType() {
        assertThat(deliveryRequestsQueue.getName()).isEqualTo("delivery.requests");
        assertThat(deliveryRequestsQueue.isDurable()).isTrue();
        assertThat(container().getQueueNames()).containsExactly("delivery.requests");
        assertThat(container().getAcknowledgeMode()).isEqualTo(AcknowledgeMode.AUTO);

        DeliveryRequestedMessage payload = request(905L);
        Message message = jsonMessageConverter.toMessage(payload, new MessageProperties());
        message.getMessageProperties().getHeaders().put("__TypeId__",
                "comp5348.store.integration.delivery.DeliveryRequestedMessage");
        message.getMessageProperties().setInferredArgumentType(DeliveryRequestedMessage.class);
        assertThat(jsonMessageConverter.fromMessage(message)).isEqualTo(payload);
    }

    private static DeliveryRequestedMessage request(long orderId) {
        return new DeliveryRequestedMessage(UUID.randomUUID().toString(), "DELIVERY_REQUESTED", orderId,
                "2026-10-18T12:00:00Z", "customer", "customer@example.com", "Mechanical Keyboard", List.of(
                        new DeliveryRequestedMessage.Pickup(1L, "1 George St", 5),
                        new DeliveryRequestedMessage.Pickup(2L, "10 Church St", 3)));
    }

    private AbstractMessageListenerContainer container() {
        return (AbstractMessageListenerContainer) registry.getListenerContainer("deliveryRequestListener");
    }

    private void dispatch(Message message) throws Exception {
        ChannelAwareMessageListener adapter = (ChannelAwareMessageListener) container().getMessageListener();
        adapter.onMessage(message, mock(Channel.class));
    }
}
