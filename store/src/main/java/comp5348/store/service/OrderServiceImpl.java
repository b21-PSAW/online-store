package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;
import comp5348.store.domain.Product;
import comp5348.store.domain.User;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.repository.OrderRepository;
import comp5348.store.repository.ProductRepository;
import comp5348.store.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Customer-facing order operations (owner: A).
 * <p>
 * {@link #placeOrder} only reserves stock; payment is taken asynchronously by {@link PaymentProcessor}, which picks
 * up {@code STOCK_RESERVED} orders. Keeping payment out of the request makes it restart-safe: if the Store dies
 * mid-payment, the job simply retries with the same idempotency key.
 */
@Service
public class OrderServiceImpl implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);
    private static final int MAX_ATTEMPTS = 3;
    /** Before the delivery request is sent. Once DELIVERY_REQUESTED is won, cancelling is no longer allowed. */
    private static final Set<OrderStatus> CANCELLABLE =
            Set.of(OrderStatus.CREATED, OrderStatus.STOCK_RESERVED, OrderStatus.PAID);

    private final OrderRepository orders;
    private final UserRepository users;
    private final ProductRepository products;
    private final OrderStockService stockService;
    private final RefundProcessor refundProcessor;
    private final NotificationPublisher notifications;
    private final OrderEmails emails;
    private final TransactionTemplate tx;

    public OrderServiceImpl(OrderRepository orders, UserRepository users, ProductRepository products,
                            OrderStockService stockService, RefundProcessor refundProcessor,
                            NotificationPublisher notifications, OrderEmails emails, TransactionTemplate tx) {
        this.orders = orders;
        this.users = users;
        this.products = products;
        this.stockService = stockService;
        this.refundProcessor = refundProcessor;
        this.notifications = notifications;
        this.emails = emails;
        this.tx = tx;
    }

    @Override
    public OrderView placeOrder(long userId, long productId, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive: " + quantity);
        }
        // Two customers buying the same product at once can collide on a stock row (optimistic lock): just retry.
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(status -> createAndReserve(userId, productId, quantity));
            } catch (ObjectOptimisticLockingFailureException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                log.info("Stock changed concurrently, retrying order placement (attempt {})", attempt + 1);
            }
        }
    }

    private OrderView createAndReserve(long userId, long productId, int quantity) {
        User user = users.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown user " + userId));
        Product product = products.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown product " + productId));

        Order order = orders.save(new Order(user, product, quantity));
        MDC.put("orderId", String.valueOf(order.getId()));
        try {
            stockService.reserve(order); // throws InsufficientStockException -> whole transaction rolls back
            order.setStatus(OrderStatus.STOCK_RESERVED);
            log.info("Order placed: user={} product={} qty={} total={}",
                    user.getUsername(), product.getName(), quantity, order.getTotalAmount());
            return OrderView.from(order);
        } finally {
            MDC.remove("orderId");
        }
    }

    /** Result of the cancel transaction: what to do after commit. */
    private record CancelOutcome(EmailNotification email, boolean refundNeeded) {
    }

    @Override
    public OrderView cancelOrder(long userId, long orderId) {
        MDC.put("orderId", String.valueOf(orderId));
        try {
            CancelOutcome outcome = tx.execute(status -> {
                Order order = findOwned(userId, orderId);
                OrderStatus current = order.getStatus();
                if (current == OrderStatus.CANCELLED) {
                    return new CancelOutcome(null, false); // already cancelled: idempotent
                }
                if (!CANCELLABLE.contains(current)) {
                    throw new CancellationNotAllowedException(orderId, current.name());
                }
                // Compare-and-set: loses if the delivery sender (or a payment failure) changed the status meanwhile
                int won = orders.failIfStatus(orderId, current, OrderStatus.CANCELLED,
                        FailureReason.CUSTOMER_CANCELLED, Instant.now());
                Order fresh = orders.findById(orderId).orElseThrow();
                if (won == 0) {
                    if (fresh.getStatus() == OrderStatus.CANCELLED) {
                        return new CancelOutcome(null, false);
                    }
                    throw new CancellationNotAllowedException(orderId, fresh.getStatus().name());
                }
                stockService.release(fresh);
                boolean refundNeeded = fresh.getPaymentStatus() == PaymentStatus.PAID;
                if (refundNeeded) {
                    fresh.setPaymentStatus(PaymentStatus.REFUND_PENDING);
                }
                log.info("Order CANCELLED by customer (was {}); refund needed: {}", current, refundNeeded);
                return new CancelOutcome(emails.cancelledByCustomer(fresh, refundNeeded), refundNeeded);
            });
            if (outcome.email() != null) {
                notifications.send(outcome.email());
            }
            if (outcome.refundNeeded()) {
                refundProcessor.processRefund(orderId, true); // if Bank is down it stays REFUND_PENDING (F6)
            }
            return getOrder(userId, orderId);
        } finally {
            MDC.remove("orderId");
        }
    }

    @Override
    public OrderView getOrder(long userId, long orderId) {
        return tx.execute(status -> OrderView.from(findOwned(userId, orderId)));
    }

    @Override
    public List<OrderView> listOrders(long userId) {
        return tx.execute(status -> orders.findByUser_IdOrderByCreatedAtDesc(userId).stream()
                .map(OrderView::from)
                .toList());
    }

    private Order findOwned(long userId, long orderId) {
        return orders.findById(orderId)
                .filter(o -> o.getUser().getId() == userId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
