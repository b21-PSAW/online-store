package comp5348.deliveryco.simulation;

import comp5348.deliveryco.domain.Delivery;
import comp5348.deliveryco.domain.DeliveryStatus;
import comp5348.deliveryco.integration.DeliveryStatusMessage;
import comp5348.deliveryco.integration.DeliveryStatusPublisher;
import comp5348.deliveryco.repository.DeliveryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

@Service
public class DeliveryProgressService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryProgressService.class);

    private final DeliveryRepository deliveries;
    private final DeliveryStatusPublisher publisher;
    private final TransactionTemplate transactions;
    private final long stageDelayMs;
    private final double lossProbability;
    private final Supplier<Instant> now;
    private final DoubleSupplier random;

    @Autowired
    public DeliveryProgressService(DeliveryRepository deliveries, DeliveryStatusPublisher publisher,
                                   PlatformTransactionManager transactionManager,
                                   @Value("${deliveryco.stage-delay-ms:5000}") long stageDelayMs,
                                   @Value("${deliveryco.loss-probability:0.05}") double lossProbability) {
        this(deliveries, publisher, transactionManager, stageDelayMs, lossProbability,
                Instant::now, () -> ThreadLocalRandom.current().nextDouble());
    }

    DeliveryProgressService(DeliveryRepository deliveries, DeliveryStatusPublisher publisher,
                            PlatformTransactionManager transactionManager, long stageDelayMs,
                            double lossProbability, Supplier<Instant> now, DoubleSupplier random) {
        if (stageDelayMs < 0 || lossProbability < 0 || lossProbability > 1) {
            throw new IllegalArgumentException("Invalid DeliveryCo simulation settings");
        }
        this.deliveries = deliveries;
        this.publisher = publisher;
        this.transactions = new TransactionTemplate(transactionManager);
        this.stageDelayMs = stageDelayMs;
        this.lossProbability = lossProbability;
        this.now = now;
        this.random = random;
    }

    public void processDueDeliveries() {
        for (Delivery delivery : deliveries.findAll()) {
            if (delivery.getStatusPublishedAt() != null && isTerminal(delivery.getStatus())) {
                continue;
            }
            try {
                processOne(delivery.getId());
            } catch (RuntimeException ex) {
                log.warn("Delivery progression failed for order {}; will check again", delivery.getOrderId(), ex);
            }
        }
    }

    void processOne(long deliveryId) {
        DeliveryStatusMessage message = transactions.execute(status -> prepare(deliveryId));
        if (message == null) {
            return;
        }

        MDC.put("orderId", String.valueOf(message.orderId()));
        try {
            publisher.publish(message);
            transactions.executeWithoutResult(status -> markPublished(deliveryId, message.eventId()));
            log.info("Delivery status published: {}", message.status());
        } finally {
            MDC.remove("orderId");
        }
    }

    private DeliveryStatusMessage prepare(long deliveryId) {
        Delivery delivery = deliveries.findById(deliveryId).orElse(null);
        if (delivery == null) {
            return null;
        }

        if (delivery.getStatusEventId() == null) {
            delivery.setStatusEventId(UUID.randomUUID().toString());
        }
        if (delivery.getStatusPublishedAt() == null) {
            deliveries.saveAndFlush(delivery);
            return messageFor(delivery);
        }
        if (isTerminal(delivery.getStatus())
                || now.get().isBefore(delivery.getStatusPublishedAt().plusMillis(stageDelayMs))) {
            return null;
        }

        DeliveryStatus next = random.getAsDouble() < lossProbability
                ? DeliveryStatus.LOST : nextStage(delivery.getStatus());
        delivery.setStatus(next);
        delivery.setStatusEventId(UUID.randomUUID().toString());
        delivery.setStatusPublishedAt(null);
        deliveries.saveAndFlush(delivery);
        return messageFor(delivery);
    }

    private DeliveryStatusMessage messageFor(Delivery delivery) {
        return new DeliveryStatusMessage(delivery.getStatusEventId(), "DELIVERY_STATUS",
                delivery.getOrderId(), delivery.getUpdatedAt().toString(),
                delivery.getId(), delivery.getStatus().name());
    }

    private void markPublished(long deliveryId, String eventId) {
        Delivery delivery = deliveries.findById(deliveryId).orElseThrow();
        if (Objects.equals(delivery.getStatusEventId(), eventId)
                && delivery.getStatusPublishedAt() == null) {
            delivery.setStatusPublishedAt(now.get());
            deliveries.saveAndFlush(delivery);
        }
    }

    private static boolean isTerminal(DeliveryStatus status) {
        return status == DeliveryStatus.DELIVERED || status == DeliveryStatus.LOST;
    }

    private static DeliveryStatus nextStage(DeliveryStatus status) {
        return switch (status) {
            case REQUEST_RECEIVED -> DeliveryStatus.PICKED_UP;
            case PICKED_UP -> DeliveryStatus.IN_TRANSIT;
            case IN_TRANSIT -> DeliveryStatus.DELIVERED;
            case DELIVERED, LOST -> throw new IllegalArgumentException("Terminal delivery status: " + status);
        };
    }
}
