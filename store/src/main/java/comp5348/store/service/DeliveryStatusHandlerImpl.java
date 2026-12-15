package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.ProcessedEvent;
import comp5348.store.integration.delivery.DeliveryStage;
import comp5348.store.integration.delivery.DeliveryStatusHandler;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.repository.OrderRepository;
import comp5348.store.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Applies DeliveryCo status updates to orders (owner: A; called by C's {@code delivery.status} listener).
 * <p>
 * In one transaction: dedup by {@code eventId}, forward-only check, status compare-and-set, stock finalisation
 * when leaving DELIVERY_REQUESTED, and recording the event id. The email is sent after commit.
 * Duplicates and stale statuses return normally (C ACKs them); see {@link DeliveryStatusHandler} for the error contract.
 */
@Service
public class DeliveryStatusHandlerImpl implements DeliveryStatusHandler {

    private static final Logger log = LoggerFactory.getLogger(DeliveryStatusHandlerImpl.class);

    /** Delivery phase in order. LOST may follow any of the first four. */
    private static final List<OrderStatus> PROGRESS = List.of(
            OrderStatus.DELIVERY_REQUESTED, OrderStatus.REQUEST_RECEIVED, OrderStatus.PICKED_UP,
            OrderStatus.IN_TRANSIT, OrderStatus.DELIVERED);

    private final OrderRepository orders;
    private final ProcessedEventRepository processedEvents;
    private final OrderStockService stockService;
    private final NotificationPublisher notifications;
    private final OrderEmails emails;
    private final TransactionTemplate tx;

    public DeliveryStatusHandlerImpl(OrderRepository orders, ProcessedEventRepository processedEvents,
                                     OrderStockService stockService, NotificationPublisher notifications,
                                     OrderEmails emails, TransactionTemplate tx) {
        this.orders = orders;
        this.processedEvents = processedEvents;
        this.stockService = stockService;
        this.notifications = notifications;
        this.emails = emails;
        this.tx = tx;
    }

    @Override
    public void applyDeliveryStatus(String eventId, long orderId, DeliveryStage stage) {
        MDC.put("orderId", String.valueOf(orderId));
        try {
            EmailNotification email = tx.execute(status -> apply(eventId, orderId, stage));
            if (email != null) {
                notifications.send(email);
            }
        } finally {
            MDC.remove("orderId");
        }
    }

    private EmailNotification apply(String eventId, long orderId, DeliveryStage stage) {
        if (processedEvents.existsById(eventId)) {
            log.info("Duplicate event {} ({}) ignored", eventId, stage);
            return null;
        }
        Order order = orders.findById(orderId).orElseThrow(() -> new UnknownOrderException(orderId));
        OrderStatus current = order.getStatus();
        OrderStatus target = OrderStatus.valueOf(stage.name());

        if (!isForward(current, target)) {
            log.info("Stale/out-of-order event {}: {} ignored, order is {}", eventId, stage, current);
            processedEvents.save(new ProcessedEvent(eventId));
            return null;
        }

        Instant now = Instant.now();
        int won = stage == DeliveryStage.LOST
                ? orders.failIfStatus(orderId, current, OrderStatus.LOST, FailureReason.PACKAGE_LOST, now)
                : orders.transitionStatus(orderId, current, target, now);
        if (won == 0) {
            // Another consumer changed the order meanwhile: roll back, C rethrows, RabbitMQ redelivers.
            throw new IllegalStateException("Order " + orderId + " changed concurrently; will retry");
        }

        Order updated = orders.findById(orderId).orElseThrow();
        if (current == OrderStatus.DELIVERY_REQUESTED) {
            // Goods are committed to DeliveryCo (normally on REQUEST_RECEIVED; also if that event arrives late)
            stockService.finalise(updated);
        }
        processedEvents.save(new ProcessedEvent(eventId));
        log.info("Delivery status applied: {} -> {}", current, target);

        return switch (stage) {
            case REQUEST_RECEIVED -> null; // spec: no email for this stage
            case PICKED_UP, IN_TRANSIT, DELIVERED -> emails.deliveryUpdate(updated, stage);
            case LOST -> emails.lost(updated);
        };
    }

    /** True if {@code target} moves the order forward within the delivery phase. */
    static boolean isForward(OrderStatus current, OrderStatus target) {
        int from = PROGRESS.indexOf(current);
        if (from < 0 || current == OrderStatus.DELIVERED) {
            return false; // not in delivery phase (PAID, CANCELLED, LOST) or already delivered
        }
        if (target == OrderStatus.LOST) {
            return true;
        }
        return PROGRESS.indexOf(target) > from;
    }
}
