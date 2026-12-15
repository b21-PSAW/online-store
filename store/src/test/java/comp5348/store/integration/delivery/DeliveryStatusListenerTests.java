package comp5348.store.integration.delivery;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class DeliveryStatusListenerTests {

    private static final String EVENT_ID = "7c1d9e44-2b6a-4a8e-9f3c-6d2e1b0a5f77";

    @Autowired RabbitListenerEndpointRegistry registry;
    @Autowired @Qualifier("deliveryStatusQueue") Queue queue;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean DeliveryStatusHandler handler;

    @ParameterizedTest
    @EnumSource(DeliveryStage.class)
    void forwardsEveryStageWithOriginalEventId(DeliveryStage stage) throws Exception {
        ObjectNode body = validBody();
        body.put("status", stage.name());

        dispatch(body.toString());

        verify(handler).applyDeliveryStatus(EVENT_ID, 42L, stage);
        assertThat(MDC.get("orderId")).isNull();
    }

    @Test
    void declaresDurableQueueAndUsesAutoAcknowledgement() {
        assertThat(queue.getName()).isEqualTo("delivery.status");
        assertThat(queue.isDurable()).isTrue();
        assertThat(container().getQueueNames()).containsExactly("delivery.status");
        assertThat(container().getAcknowledgeMode()).isEqualTo(AcknowledgeMode.AUTO);
        assertThat(container().isRunning()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "eventType", "orderId", "occurredAt", "deliveryId", "status"})
    void missingContractFieldIsDiscarded(String field) throws Exception {
        ObjectNode body = validBody();
        body.remove(field);

        dispatch(body.toString());

        verifyNoInteractions(handler);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "eventId=", "eventId=not-a-uuid", "eventId=1-1-1-1-1",
            "eventType=DELIVERY_REQUESTED", "status=", "status=UNKNOWN",
            "occurredAt=", "occurredAt=not-a-time", "occurredAt=2026-10-18T12:00:00+01:00"
    })
    void invalidContractValueIsDiscarded(String invalid) throws Exception {
        String[] pair = invalid.split("=", 2);
        ObjectNode body = validBody();
        body.put(pair[0], pair[1]);

        dispatch(body.toString());

        verifyNoInteractions(handler);
    }

    @ParameterizedTest
    @ValueSource(strings = {"orderId", "deliveryId"})
    void nonPositiveIdIsDiscarded(String field) throws Exception {
        ObjectNode body = validBody();
        body.put(field, 0);
        dispatch(body.toString());
        body.put(field, -1);
        dispatch(body.toString());

        verifyNoInteractions(handler);
    }

    @Test
    void malformedJsonLogsWarningAndReturns(CapturedOutput output) throws Exception {
        dispatch("{invalid");

        verifyNoInteractions(handler);
        assertThat(output.getOut()).contains("WARN", "Discarding malformed delivery status");
    }

    @Test
    void unknownOrderLogsWarningAndReturns(CapturedOutput output) throws Exception {
        doThrow(new DeliveryStatusHandler.UnknownOrderException(42L)).when(handler)
                .applyDeliveryStatus(EVENT_ID, 42L, DeliveryStage.PICKED_UP);

        dispatch(validBody().toString());

        assertThat(output.getOut()).contains("WARN", "Discarding delivery status for unknown order 42");
        assertThat(MDC.get("orderId")).isNull();
    }

    @Test
    void databaseFailureEscapesForRedelivery() {
        doThrow(new DataAccessResourceFailureException("database offline")).when(handler)
                .applyDeliveryStatus(EVENT_ID, 42L, DeliveryStage.PICKED_UP);

        assertThatThrownBy(() -> dispatch(validBody().toString()))
                .hasRootCauseInstanceOf(DataAccessResourceFailureException.class)
                .hasRootCauseMessage("database offline");
        assertThat(MDC.get("orderId")).isNull();
    }

    @Test
    void businessExceptionIsNotMistakenForInvalidJson() {
        doThrow(new IllegalArgumentException("business failure")).when(handler)
                .applyDeliveryStatus(EVENT_ID, 42L, DeliveryStage.PICKED_UP);

        assertThatThrownBy(() -> dispatch(validBody().toString()))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("business failure");
    }

    @Test
    void repeatedEventIsDelegatedToHandlersDeduplication() throws Exception {
        String body = validBody().toString();
        dispatch(body);
        dispatch(body);

        verify(handler, times(2)).applyDeliveryStatus(EVENT_ID, 42L, DeliveryStage.PICKED_UP);
    }

    @Test
    void setsOrderContextAndRestoresItAfterHandlerClearsIt() throws Exception {
        MDC.put("orderId", "previous");
        try {
            doAnswer(invocation -> {
                assertThat(MDC.get("orderId")).isEqualTo("42");
                MDC.remove("orderId");
                return null;
            }).when(handler).applyDeliveryStatus(EVENT_ID, 42L, DeliveryStage.PICKED_UP);

            dispatch(validBody().toString());

            assertThat(MDC.get("orderId")).isEqualTo("previous");
        } finally {
            MDC.remove("orderId");
        }
    }

    private ObjectNode validBody() {
        return objectMapper.createObjectNode()
                .put("eventId", EVENT_ID)
                .put("eventType", "DELIVERY_STATUS")
                .put("orderId", 42L)
                .put("occurredAt", "2026-10-18T12:00:00Z")
                .put("deliveryId", 7L)
                .put("status", "PICKED_UP");
    }

    private AbstractMessageListenerContainer container() {
        return (AbstractMessageListenerContainer) registry.getListenerContainer("deliveryStatusListener");
    }

    private void dispatch(String json) throws Exception {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", "comp5348.deliveryco.integration.DeliveryStatusMessage");
        Message message = new Message(json.getBytes(StandardCharsets.UTF_8), properties);
        ChannelAwareMessageListener adapter = (ChannelAwareMessageListener) container().getMessageListener();
        adapter.onMessage(message, mock(Channel.class));
    }
}
