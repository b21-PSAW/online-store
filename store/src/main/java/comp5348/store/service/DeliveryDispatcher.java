package comp5348.store.service;

import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.integration.delivery.DeliveryRequest;
import comp5348.store.integration.delivery.DeliveryRequestPublisher;
import comp5348.store.repository.OrderAllocationRepository;
import comp5348.store.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Sends delivery requests once the cancellation window has passed (owner: A).
 * <p>
 * The window lives in the DB ({@code paidAt}), not in memory, so it survives a Store restart.
 * Send is mutually exclusive with customer cancel: both are compare-and-sets from PAID, exactly one wins.
 * Order of operations: (1) win {@code PAID → DELIVERY_REQUESTED} and commit, (2) publish,
 * (3) if publishing fails, revert to PAID so the next run retries. Winning step (1) is the cancellation cut-off.
 */
@Component
public class DeliveryDispatcher {

    private static final Logger log = LoggerFactory.getLogger(DeliveryDispatcher.class);

    private final OrderRepository orders;
    private final OrderAllocationRepository allocations;
    private final DeliveryRequestPublisher publisher;
    private final TransactionTemplate tx;
    private final long cancellationWindowMs;

    public DeliveryDispatcher(OrderRepository orders, OrderAllocationRepository allocations,
                              DeliveryRequestPublisher publisher, TransactionTemplate tx,
                              @Value("${store.cancellation-window-ms:10000}") long cancellationWindowMs) {
        this.orders = orders;
        this.allocations = allocations;
        this.publisher = publisher;
        this.tx = tx;
        this.cancellationWindowMs = cancellationWindowMs;
    }

    @Scheduled(fixedDelayString = "${store.delivery.poll-interval-ms:1000}")
    public void dispatchDueOrders() {
        dispatchDue(Instant.now());
    }

    /** Dispatches every PAID order paid before {@code now - window}. Returns the ids actually sent. */
    public List<Long> dispatchDue(Instant now) {
        Instant cutoff = now.minusMillis(cancellationWindowMs);
        List<Long> ids = tx.execute(status -> orders.findByStatusAndPaidAtBefore(OrderStatus.PAID, cutoff)
                .stream().map(Order::getId).toList());
        List<Long> sent = new ArrayList<>();
        for (Long id : ids) {
            if (dispatch(id)) {
                sent.add(id);
            }
        }
        return sent;
    }

    /** Returns true if the delivery request was published. */
    public boolean dispatch(long orderId) {
        MDC.put("orderId", String.valueOf(orderId));
        try {
            DeliveryRequest request = tx.execute(status -> {
                int won = orders.transitionStatus(orderId, OrderStatus.PAID, OrderStatus.DELIVERY_REQUESTED, Instant.now());
                if (won == 0) {
                    return null; // customer cancelled first
                }
                Order o = orders.findById(orderId).orElseThrow();
                List<DeliveryRequest.Pickup> pickups = allocations.findByOrder_Id(orderId).stream()
                        .map(a -> new DeliveryRequest.Pickup(a.getWarehouse().getId(), a.getWarehouse().getAddress(),
                                a.getQuantity()))
                        .toList();
                return new DeliveryRequest(orderId, o.getUser().getUsername(), o.getUser().getEmail(),
                        o.getProduct().getName(), pickups);
            });
            if (request == null) {
                log.info("Not dispatching: order is no longer PAID");
                return false;
            }
            try {
                publisher.publish(request);
                log.info("Delivery requested ({} pickup(s)); cancellation no longer possible", request.pickups().size());
                return true;
            } catch (RuntimeException e) {
                log.error("Publishing delivery request failed; reverting to PAID for retry", e);
                tx.executeWithoutResult(status ->
                        orders.transitionStatus(orderId, OrderStatus.DELIVERY_REQUESTED, OrderStatus.PAID, Instant.now()));
                return false;
            }
        } finally {
            MDC.remove("orderId");
        }
    }
}
