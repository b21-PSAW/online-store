package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;
import comp5348.store.domain.Product;
import comp5348.store.domain.Stock;
import comp5348.store.domain.User;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.EmailTemplate;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.integration.payment.PaymentGateway;
import comp5348.store.integration.payment.PaymentResult;
import comp5348.store.repository.OrderAllocationRepository;
import comp5348.store.repository.OrderRepository;
import comp5348.store.repository.ProductRepository;
import comp5348.store.repository.StockRepository;
import comp5348.store.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A steps 1–2: order placement with multi-warehouse reservation, and payment orchestration (incl. F2).
 * Bank and RabbitMQ are mocked; the scheduler is off in tests, so the payment job is driven directly.
 * Assertions compare before/after because tests share the seeded data.
 */
@SpringBootTest
class OrderPlacementAndPaymentTests {

    @MockitoBean PaymentGateway paymentGateway;
    @MockitoBean NotificationPublisher notifications;

    @Autowired OrderService orderService;
    @Autowired PaymentProcessor paymentProcessor;
    @Autowired OrderRepository orders;
    @Autowired OrderAllocationRepository allocations;
    @Autowired StockRepository stock;
    @Autowired UserRepository users;
    @Autowired ProductRepository products;
    @Autowired TransactionTemplate tx;

    private long customerId() {
        return users.findByUsername("customer").orElseThrow().getId();
    }

    private long productId(String name) {
        return products.findByName(name).orElseThrow().getId();
    }

    private int available(long productId) {
        return stock.findByProduct_IdOrderByAvailableDesc(productId).stream().mapToInt(Stock::getAvailable).sum();
    }

    private int reserved(long productId) {
        return stock.findByProduct_IdOrderByAvailableDesc(productId).stream().mapToInt(Stock::getReserved).sum();
    }

    // ---------- step 1: placement ----------

    @Test
    void orderLargerThanAnyWarehouseIsSplitAcrossWarehouses() {
        long keyboard = productId("Mechanical Keyboard");
        int availableBefore = available(keyboard);
        int reservedBefore = reserved(keyboard);

        OrderView view = orderService.placeOrder(customerId(), keyboard, 8); // no single warehouse has 8

        assertThat(view.status()).isEqualTo(OrderStatus.STOCK_RESERVED);
        assertThat(view.cancellable()).isTrue();
        var split = allocations.findByOrder_Id(view.id());
        assertThat(split).hasSizeGreaterThan(1);
        assertThat(split.stream().mapToInt(a -> a.getQuantity()).sum()).isEqualTo(8);
        assertThat(available(keyboard)).isEqualTo(availableBefore - 8);
        assertThat(reserved(keyboard)).isEqualTo(reservedBefore + 8);
    }

    @Test
    void insufficientStockRejectsWithoutCreatingAnOrder() {
        long monitor = productId("27-inch Monitor");
        long ordersBefore = orders.count();
        int availableBefore = available(monitor);

        assertThatThrownBy(() -> orderService.placeOrder(customerId(), monitor, availableBefore + 1))
                .isInstanceOf(OrderService.InsufficientStockException.class);

        assertThat(orders.count()).isEqualTo(ordersBefore);
        assertThat(available(monitor)).isEqualTo(availableBefore);
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> orderService.placeOrder(customerId(), productId("Wireless Mouse"), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void customersCannotSeeOtherCustomersOrders() {
        OrderView view = orderService.placeOrder(customerId(), productId("Wireless Mouse"), 1);
        long alice = users.findByUsername("alice").orElseThrow().getId();

        assertThat(orderService.getOrder(customerId(), view.id()).id()).isEqualTo(view.id());
        assertThatThrownBy(() -> orderService.getOrder(alice, view.id()))
                .isInstanceOf(OrderService.OrderNotFoundException.class);
        assertThat(orderService.listOrders(customerId())).extracting(OrderView::id).contains(view.id());
    }

    // ---------- step 2: payment ----------

    @Test
    void successfulPaymentMarksOrderPaid() {
        when(paymentGateway.pay(any())).thenReturn(PaymentResult.completed(99L));
        OrderView view = orderService.placeOrder(customerId(), productId("Wireless Mouse"), 2);

        paymentProcessor.processPayment(view.id());

        Order order = orders.findById(view.id()).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(order.getPaidAt()).isNotNull();
        verify(notifications, never()).send(any());
    }

    @Test
    void declinedPaymentCancelsReleasesStockAndEmails() {
        when(paymentGateway.pay(any())).thenReturn(PaymentResult.declined(100L, "INSUFFICIENT_FUNDS"));
        long mouse = productId("Wireless Mouse");
        int availableBefore = available(mouse);
        OrderView view = orderService.placeOrder(customerId(), mouse, 3);

        paymentProcessor.processPayment(view.id());

        Order order = orders.findById(view.id()).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getFailureReason()).isEqualTo(FailureReason.PAYMENT_DECLINED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.NONE);
        assertThat(available(mouse)).isEqualTo(availableBefore); // reservation released

        ArgumentCaptor<EmailNotification> email = ArgumentCaptor.forClass(EmailNotification.class);
        verify(notifications).send(email.capture());
        assertThat(email.getValue().orderId()).isEqualTo(view.id());
        assertThat(email.getValue().template()).isEqualTo(EmailTemplate.ORDER_CANCELLED);
        assertThat(email.getValue().body()).contains("INSUFFICIENT_FUNDS");
    }

    @Test
    void bankUnavailableCancelsAsPaymentTimeout() {
        when(paymentGateway.pay(any())).thenReturn(PaymentResult.unavailable("timeout after 3 attempts"));
        OrderView view = orderService.placeOrder(customerId(), productId("Wireless Mouse"), 1);

        paymentProcessor.processPayment(view.id());

        Order order = orders.findById(view.id()).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getFailureReason()).isEqualTo(FailureReason.PAYMENT_TIMEOUT);
    }

    @Test
    void gatewayExceptionLeavesOrderForRetry() {
        when(paymentGateway.pay(any())).thenThrow(new RuntimeException("boom"));
        OrderView view = orderService.placeOrder(customerId(), productId("Wireless Mouse"), 1);

        paymentProcessor.processPayment(view.id()); // must not throw

        assertThat(orders.findById(view.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.STOCK_RESERVED);
    }

    @Test
    void paymentThatCompletesAfterCustomerCancelledIsRefunded() {
        when(paymentGateway.pay(any())).thenReturn(PaymentResult.completed(101L));
        when(paymentGateway.refund(any())).thenReturn(PaymentResult.completed(102L));
        OrderView view = orderService.placeOrder(customerId(), productId("Wireless Mouse"), 1);
        // Simulate a customer cancel landing while the Bank call is in flight
        when(paymentGateway.pay(any())).thenAnswer(inv -> {
            tx.executeWithoutResult(s -> orders.failIfStatus(view.id(), OrderStatus.STOCK_RESERVED,
                    OrderStatus.CANCELLED, FailureReason.CUSTOMER_CANCELLED, java.time.Instant.now()));
            return PaymentResult.completed(101L);
        });

        paymentProcessor.processPayment(view.id());

        Order order = orders.findById(view.id()).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        verify(paymentGateway).refund(any());
    }
}
