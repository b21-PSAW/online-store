package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.integration.payment.PaymentGateway;
import comp5348.store.integration.payment.PaymentRequest;
import comp5348.store.integration.payment.PaymentResult;
import comp5348.store.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Takes payment for {@code STOCK_RESERVED} orders (owner: A).
 * <p>
 * The Bank call happens <b>outside</b> any DB transaction. Afterwards the result is applied with a
 * compare-and-set, so a customer cancel that happened meanwhile is never overwritten:
 * <ul>
 *   <li>COMPLETED → {@code STOCK_RESERVED → PAID} (starts the cancellation window via {@code paidAt}).
 *       If the order was cancelled meanwhile, the money is refunded straight away.</li>
 *   <li>DECLINED / UNAVAILABLE → F2: {@code CANCELLED} with PAYMENT_DECLINED / PAYMENT_TIMEOUT, stock released,
 *       customer emailed.</li>
 * </ul>
 * Restart-safe: if the Store crashes after Bank charged but before PAID was saved, the next run calls Bank again
 * with the same idempotency key and gets the original result back.
 */
@Component
public class PaymentProcessor {

    private static final Logger log = LoggerFactory.getLogger(PaymentProcessor.class);

    private final OrderRepository orders;
    private final PaymentGateway paymentGateway;
    private final OrderStockService stockService;
    private final NotificationPublisher notifications;
    private final OrderEmails emails;
    private final RefundProcessor refundProcessor;
    private final TransactionTemplate tx;

    public PaymentProcessor(OrderRepository orders, PaymentGateway paymentGateway, OrderStockService stockService,
                            NotificationPublisher notifications, OrderEmails emails, RefundProcessor refundProcessor,
                            TransactionTemplate tx) {
        this.orders = orders;
        this.paymentGateway = paymentGateway;
        this.stockService = stockService;
        this.notifications = notifications;
        this.emails = emails;
        this.refundProcessor = refundProcessor;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${store.payment.poll-interval-ms:1000}")
    public void processPendingPayments() {
        List<Long> ids = tx.execute(status -> orders.findByStatusOrderByCreatedAtAsc(OrderStatus.STOCK_RESERVED)
                .stream().map(Order::getId).toList());
        for (Long id : ids) {
            processPayment(id);
        }
    }

    /** Takes payment for one order. Public so tests (and a future admin endpoint) can drive it directly. */
    public void processPayment(long orderId) {
        MDC.put("orderId", String.valueOf(orderId));
        try {
            PaymentRequest request = tx.execute(status -> orders.findById(orderId)
                    .filter(o -> o.getStatus() == OrderStatus.STOCK_RESERVED)
                    .map(o -> new PaymentRequest(o.getId(), o.getUser().getBankAccountNumber(), o.getTotalAmount()))
                    .orElse(null));
            if (request == null) {
                return; // already handled or cancelled
            }

            log.info("Requesting payment of {} from {}", request.amount(), request.customerAccountNumber());
            PaymentResult result = paymentGateway.pay(request);
            log.info("Payment result: {}", result);

            switch (result.outcome()) {
                case COMPLETED -> onPaid(request);
                case DECLINED -> onPaymentFailed(orderId, FailureReason.PAYMENT_DECLINED, result.failureReason());
                case UNAVAILABLE -> onPaymentFailed(orderId, FailureReason.PAYMENT_TIMEOUT, result.failureReason());
            }
        } catch (RuntimeException e) {
            // Leave the order STOCK_RESERVED; the next run retries with the same idempotency key.
            log.error("Payment processing failed, will retry", e);
        } finally {
            MDC.remove("orderId");
        }
    }

    private void onPaid(PaymentRequest request) {
        Integer won = tx.execute(status -> orders.markPaidIfReserved(request.orderId(), Instant.now()));
        if (won != null && won == 1) {
            log.info("Order PAID; cancellation window started");
            return;
        }
        // The customer cancelled while we were talking to the Bank: the money was taken, so give it back.
        log.warn("Order was cancelled during payment; refunding");
        tx.executeWithoutResult(status -> orders.updatePaymentStatus(request.orderId(), PaymentStatus.NONE,
                PaymentStatus.REFUND_PENDING, Instant.now()));
        refundProcessor.processRefund(request.orderId(), true); // retried by RefundProcessor if Bank is down
    }

    private void onPaymentFailed(long orderId, FailureReason reason, String detail) {
        EmailNotification email = tx.execute(status -> {
            int won = orders.failIfStatus(orderId, OrderStatus.STOCK_RESERVED, OrderStatus.CANCELLED, reason,
                    Instant.now());
            if (won == 0) {
                return null; // cancelled by the customer meanwhile; their cancel already released stock
            }
            Order order = orders.findById(orderId).orElseThrow();
            stockService.release(order);
            log.info("Order CANCELLED: {} ({})", reason, detail);
            return emails.cancelled(order, reason, detail);
        });
        if (email != null) {
            notifications.send(email); // after commit: never email about a cancel that rolled back
        }
    }
}
