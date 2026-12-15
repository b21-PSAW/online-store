package comp5348.store.service;

import comp5348.store.domain.PaymentStatus;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.integration.payment.PaymentGateway;
import comp5348.store.integration.payment.PaymentOutcome;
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
 * Refunds orders whose {@code paymentStatus} is REFUND_PENDING (owner: A).
 * <p>
 * Called right after a customer cancels a paid order, and retried by a scheduled job while Bank is down (F6).
 * Every attempt uses the same {@code REFUND-{orderId}} key, so retries never refund twice. The switch to REFUNDED
 * is a compare-and-set, so only one caller sends the "refund completed" email.
 */
@Component
public class RefundProcessor {

    private static final Logger log = LoggerFactory.getLogger(RefundProcessor.class);

    private final OrderRepository orders;
    private final PaymentGateway paymentGateway;
    private final NotificationPublisher notifications;
    private final OrderEmails emails;
    private final TransactionTemplate tx;

    public RefundProcessor(OrderRepository orders, PaymentGateway paymentGateway, NotificationPublisher notifications,
                           OrderEmails emails, TransactionTemplate tx) {
        this.orders = orders;
        this.paymentGateway = paymentGateway;
        this.notifications = notifications;
        this.emails = emails;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${store.refund.retry-interval-ms:10000}")
    public void processPendingRefunds() {
        List<Long> ids = tx.execute(status -> orders.findByPaymentStatusOrderByUpdatedAtAsc(PaymentStatus.REFUND_PENDING)
                .stream().map(o -> o.getId()).toList());
        for (Long id : ids) {
            processRefund(id, false);
        }
    }

    /**
     * Attempts the refund once.
     *
     * @param notifyIfPending email the customer that the refund is pending if this attempt fails
     *                        (true on the first attempt only, so retries don't spam)
     */
    public void processRefund(long orderId, boolean notifyIfPending) {
        MDC.put("orderId", String.valueOf(orderId));
        try {
            PaymentRequest request = tx.execute(status -> orders.findById(orderId)
                    .filter(o -> o.getPaymentStatus() == PaymentStatus.REFUND_PENDING)
                    .map(o -> new PaymentRequest(o.getId(), o.getUser().getBankAccountNumber(), o.getTotalAmount()))
                    .orElse(null));
            if (request == null) {
                return;
            }

            log.info("Requesting refund of {} to {}", request.amount(), request.customerAccountNumber());
            PaymentResult result = paymentGateway.refund(request);
            log.info("Refund result: {}", result);

            EmailNotification email;
            if (result.outcome() == PaymentOutcome.COMPLETED) {
                email = tx.execute(status -> {
                    int won = orders.updatePaymentStatus(orderId, PaymentStatus.REFUND_PENDING, PaymentStatus.REFUNDED,
                            Instant.now());
                    return won == 1 ? emails.refunded(orders.findById(orderId).orElseThrow()) : null;
                });
            } else {
                log.warn("Refund not completed ({}), will retry", result.outcome());
                email = notifyIfPending
                        ? tx.execute(status -> emails.refundPending(orders.findById(orderId).orElseThrow()))
                        : null;
            }
            if (email != null) {
                notifications.send(email);
            }
        } catch (RuntimeException e) {
            log.error("Refund attempt failed, will retry", e);
        } finally {
            MDC.remove("orderId");
        }
    }
}
