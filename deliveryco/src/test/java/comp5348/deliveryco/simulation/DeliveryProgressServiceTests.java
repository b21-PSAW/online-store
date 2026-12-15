package comp5348.deliveryco.simulation;

import comp5348.deliveryco.domain.Delivery;
import comp5348.deliveryco.domain.DeliveryStatus;
import comp5348.deliveryco.domain.Pickup;
import comp5348.deliveryco.integration.DeliveryStatusMessage;
import comp5348.deliveryco.integration.DeliveryStatusPublisher;
import comp5348.deliveryco.repository.DeliveryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
class DeliveryProgressServiceTests {

    @Autowired DeliveryRepository deliveries;
    @Autowired PlatformTransactionManager transactionManager;

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-10-19T00:00:00Z"));
    private DeliveryStatusPublisher publisher;

    @BeforeEach
    void setUp() {
        deliveries.deleteAll();
        publisher = mock(DeliveryStatusPublisher.class);
    }

    @AfterEach
    void cleanUp() {
        deliveries.deleteAll();
    }

    @Test
    void publishesRequestReceivedThenAdvancesAtConfiguredIntervals() {
        long id = saveDelivery(1001L);
        DeliveryProgressService service = service(5_000, 0);

        service.processOne(id);
        assertThat(saved(id).getStatus()).isEqualTo(DeliveryStatus.REQUEST_RECEIVED);
        assertThat(saved(id).getStatusPublishedAt()).isEqualTo(now.get());

        now.set(now.get().plusMillis(4_999));
        service.processOne(id);
        verify(publisher, times(1)).publish(any());

        now.set(now.get().plusMillis(1));
        service.processOne(id);
        now.set(now.get().plusMillis(5_000));
        service.processOne(id);
        now.set(now.get().plusMillis(5_000));
        service.processOne(id);
        now.set(now.get().plusMillis(5_000));
        service.processOne(id);

        ArgumentCaptor<DeliveryStatusMessage> sent = ArgumentCaptor.forClass(DeliveryStatusMessage.class);
        verify(publisher, times(4)).publish(sent.capture());
        assertThat(sent.getAllValues()).extracting(DeliveryStatusMessage::status).containsExactly(
                "REQUEST_RECEIVED", "PICKED_UP", "IN_TRANSIT", "DELIVERED");
        assertThat(sent.getAllValues()).allSatisfy(message -> {
            assertThat(message.eventType()).isEqualTo("DELIVERY_STATUS");
            assertThat(message.orderId()).isEqualTo(1001L);
            assertThat(message.deliveryId()).isEqualTo(id);
            assertThat(UUID.fromString(message.eventId())).isNotNull();
            assertThat(Instant.parse(message.occurredAt())).isNotNull();
        });
        assertThat(saved(id).getStatus()).isEqualTo(DeliveryStatus.DELIVERED);
    }

    @Test
    void resumesFromStoredProgressAfterRestart() {
        long id = saveDelivery(1002L);
        service(5_000, 0).processOne(id);
        String firstEventId = saved(id).getStatusEventId();

        now.set(now.get().plusMillis(5_000));
        service(5_000, 0).processDueDeliveries();

        Delivery resumed = saved(id);
        assertThat(resumed.getStatus()).isEqualTo(DeliveryStatus.PICKED_UP);
        assertThat(resumed.getStatusEventId()).isNotEqualTo(firstEventId);
        assertThat(resumed.getStatusPublishedAt()).isEqualTo(now.get());
    }

    @Test
    void lossProbabilityCanForceLossAndTerminalStatusDoesNotAdvance() {
        long id = saveDelivery(1003L);
        DeliveryProgressService service = service(5_000, 1);
        service.processOne(id);

        now.set(now.get().plusMillis(5_000));
        service.processOne(id);
        now.set(now.get().plusMillis(5_000));
        service.processOne(id);

        ArgumentCaptor<DeliveryStatusMessage> sent = ArgumentCaptor.forClass(DeliveryStatusMessage.class);
        verify(publisher, times(2)).publish(sent.capture());
        assertThat(sent.getAllValues()).extracting(DeliveryStatusMessage::status)
                .containsExactly("REQUEST_RECEIVED", "LOST");
        assertThat(saved(id).getStatus()).isEqualTo(DeliveryStatus.LOST);
    }

    @Test
    void publishFailureLeavesStatusPendingAndResendsSameEventId() {
        long id = saveDelivery(1004L);
        DeliveryProgressService service = service(5_000, 0);
        String eventId = saved(id).getStatusEventId();
        doThrow(new AmqpException("broker unavailable")).doNothing().when(publisher).publish(any());

        assertThatThrownBy(() -> service.processOne(id)).isInstanceOf(AmqpException.class);
        assertThat(saved(id).getStatusPublishedAt()).isNull();

        service.processOne(id);

        ArgumentCaptor<DeliveryStatusMessage> sent = ArgumentCaptor.forClass(DeliveryStatusMessage.class);
        verify(publisher, times(2)).publish(sent.capture());
        assertThat(sent.getAllValues()).extracting(DeliveryStatusMessage::eventId)
                .containsExactly(eventId, eventId);
        assertThat(saved(id).getStatusPublishedAt()).isEqualTo(now.get());
    }

    private DeliveryProgressService service(long delayMs, double lossProbability) {
        return new DeliveryProgressService(deliveries, publisher, transactionManager,
                delayMs, lossProbability, now::get, () -> 0.5);
    }

    private long saveDelivery(long orderId) {
        return deliveries.saveAndFlush(new Delivery(orderId, "customer", "customer@example.com",
                "Mechanical Keyboard", List.of(new Pickup(1L, "1 George St", 2)))).getId();
    }

    private Delivery saved(long id) {
        return deliveries.findById(id).orElseThrow();
    }
}
