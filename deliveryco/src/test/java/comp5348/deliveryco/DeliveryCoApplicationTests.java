package comp5348.deliveryco;

import comp5348.deliveryco.domain.Delivery;
import comp5348.deliveryco.domain.DeliveryStatus;
import comp5348.deliveryco.domain.Pickup;
import comp5348.deliveryco.repository.DeliveryRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class DeliveryCoApplicationTests {

    @Autowired DeliveryRepository deliveries;
    @Autowired EntityManager entityManager;

    @Test
    void contextLoads() {
    }

    @Test
    @Transactional
    void savesDeliveryWithMultiplePickups() {
        deliveries.saveAndFlush(delivery(100L));
        Delivery saved = deliveries.findByOrderId(100L).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(DeliveryStatus.REQUEST_RECEIVED);
        assertThat(saved.getProductName()).isEqualTo("Mechanical Keyboard");
        assertThat(saved.getPickups()).hasSize(2);
    }

    @Test
    @Transactional
    void oneDeliveryPerOrder() {
        deliveries.saveAndFlush(delivery(200L));
        assertThatThrownBy(() -> deliveries.saveAndFlush(delivery(200L)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void persistsCurrentStatusPublicationFields() {
        Delivery delivery = delivery(300L);
        String eventId = UUID.randomUUID().toString();
        Instant publishedAt = Instant.parse("2026-10-19T01:00:00Z");
        delivery.setStatusEventId(eventId);
        delivery.setStatusPublishedAt(publishedAt);
        deliveries.saveAndFlush(delivery);
        entityManager.clear();

        Delivery saved = deliveries.findByOrderId(300L).orElseThrow();
        assertThat(saved.getStatusEventId()).isEqualTo(eventId);
        assertThat(saved.getStatusPublishedAt()).isEqualTo(publishedAt);
    }

    private static Delivery delivery(Long orderId) {
        return new Delivery(orderId, "customer", "customer@example.com", "Mechanical Keyboard", List.of(
                new Pickup(1L, "1 George St, Sydney NSW", 5),
                new Pickup(2L, "10 Church St, Parramatta NSW", 3)));
    }
}
