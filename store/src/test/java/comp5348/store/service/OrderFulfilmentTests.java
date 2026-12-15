package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;
import comp5348.store.domain.Stock;
import comp5348.store.integration.delivery.DeliveryRequest;
import comp5348.store.integration.delivery.DeliveryRequestPublisher;
import comp5348.store.integration.delivery.DeliveryStage;
import comp5348.store.integration.delivery.DeliveryStatusHandler;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.EmailTemplate;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.integration.payment.PaymentGateway;
import comp5348.store.integration.payment.PaymentResult;
import comp5348.store.repository.OrderRepository;
import comp5348.store.repository.ProductRepository;
import comp5348.store.repository.StockRepository;
import comp5348.store.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A steps 3–5: cancellation window + delivery dispatch, cancel/refund (F6), and delivery status handling.
 * Tests share seeded data, so assertions filter by order id and compare stock before/after.
 */
@SpringBootTest
class OrderFulfilmentTests {

    @MockitoBean PaymentGateway paymentGateway;
    @MockitoBean NotificationPublisher notifications;
    @MockitoBean DeliveryRequestPublisher deliveryPublisher;

    @Autowired OrderService orderService;
    @Autowired PaymentProcessor paymentProcessor;
    @Autowired DeliveryDispatcher dispatcher;
    @Autowired RefundProcessor refundProcessor;
    @Autowired DeliveryStatusHandler statusHandler;
    @Autowired OrderRepository orders;
    @Autowired StockRepository stock;
    @Autowired UserRepository users;
    @Autowired ProductRepository products;

    private long customer;
    private long mouse;

    @BeforeEach
    void setUp() {
        customer = users.findByUsername("customer").orElseThrow().getId();
        mouse = products.findByName("Wireless Mouse").orElseThrow().getId();
        when(paymentGateway.pay(any())).thenReturn(PaymentResult.completed(1L));
    }

    // ---------- helpers ----------

    private long paidOrder(int qty) {
        long id = orderService.placeOrder(customer, mouse, qty).id();
        paymentProcessor.processPayment(id);
        assertThat(status(id)).isEqualTo(OrderStatus.PAID);
        return id;
    }

    /** Pretends the cancellation window has passed. */
    private Instant afterWindow() {
        return Instant.now().plusSeconds(3600);
    }

    private long dispatchedOrder(int qty) {
        long id = paidOrder(qty);
        assertThat(dispatcher.dispatchDue(afterWindow())).contains(id);
        return id;
    }

    private Order order(long id) {
        return orders.findById(id).orElseThrow();
    }

    private OrderStatus status(long id) {
        return order(id).getStatus();
    }

    private int available() {
        return stock.findByProduct_IdOrderByAvailableDesc(mouse).stream().mapToInt(Stock::getAvailable).sum();
    }

    private int reserved() {
        return stock.findByProduct_IdOrderByAvailableDesc(mouse).stream().mapToInt(Stock::getReserved).sum();
    }

    private List<EmailNotification> emailsFor(long orderId) {
        ArgumentCaptor<EmailNotification> captor = ArgumentCaptor.forClass(EmailNotification.class);
        verify(notifications, atLeast(0)).send(captor.capture());
        return captor.getAllValues().stream().filter(e -> e.orderId() == orderId).toList();
    }

    private List<DeliveryRequest> deliveryRequestsFor(long orderId) {
        ArgumentCaptor<DeliveryRequest> captor = ArgumentCaptor.forClass(DeliveryRequest.class);
        verify(deliveryPublisher, atLeast(0)).publish(captor.capture());
        return captor.getAllValues().stream().filter(r -> r.orderId() == orderId).toList();
    }

    private void deliver(long orderId, DeliveryStage stage) {
        statusHandler.applyDeliveryStatus(UUID.randomUUID().toString(), orderId, stage);
    }

    // ---------- step 3: cancellation window + dispatch ----------

    @Test
    void paidOrderIsNotDispatchedWithinTheCancellationWindow() {
        long id = paidOrder(1);

        dispatcher.dispatchDue(Instant.now());

        assertThat(status(id)).isEqualTo(OrderStatus.PAID);
        assertThat(deliveryRequestsFor(id)).isEmpty();
    }

    @Test
    void paidOrderIsDispatchedAfterTheWindowWithPickups() {
        long id = dispatchedOrder(2);

        assertThat(status(id)).isEqualTo(OrderStatus.DELIVERY_REQUESTED);
        DeliveryRequest request = deliveryRequestsFor(id).get(0);
        assertThat(request.recipientEmail()).isEqualTo("customer@example.com");
        assertThat(request.productName()).isEqualTo("Wireless Mouse");
        assertThat(request.pickups().stream().mapToInt(DeliveryRequest.Pickup::quantity).sum()).isEqualTo(2);
    }

    @Test
    void publishFailureRevertsToPaidForRetry() {
        long id = paidOrder(1);
        doThrow(new RuntimeException("RabbitMQ down")).when(deliveryPublisher).publish(any());

        assertThat(dispatcher.dispatchDue(afterWindow())).doesNotContain(id);

        assertThat(status(id)).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void cancelledOrderIsNeverDispatched() {
        when(paymentGateway.refund(any())).thenReturn(PaymentResult.completed(2L));
        long id = paidOrder(1);
        orderService.cancelOrder(customer, id);

        assertThat(dispatcher.dispatchDue(afterWindow())).doesNotContain(id);
        assertThat(deliveryRequestsFor(id)).isEmpty();
    }

    // ---------- step 4: cancel + refund ----------

    @Test
    void cancellingPaidOrderReleasesStockRefundsAndEmails() {
        when(paymentGateway.refund(any())).thenReturn(PaymentResult.completed(2L));
        int availableBefore = available();
        long id = paidOrder(3);

        OrderView view = orderService.cancelOrder(customer, id);

        assertThat(view.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(view.failureReason()).isEqualTo(FailureReason.CUSTOMER_CANCELLED);
        assertThat(view.paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(available()).isEqualTo(availableBefore);
        assertThat(emailsFor(id)).extracting(EmailNotification::template)
                .containsExactly(EmailTemplate.ORDER_CANCELLED, EmailTemplate.REFUNDED);
    }

    @Test
    void refundStaysPendingWhileBankIsDownThenRetrySucceeds() {
        when(paymentGateway.refund(any())).thenReturn(PaymentResult.unavailable("timeout"));
        long id = paidOrder(1);

        OrderView view = orderService.cancelOrder(customer, id);
        assertThat(view.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(view.paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);

        refundProcessor.processPendingRefunds(); // still down: no extra email
        assertThat(order(id).getPaymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);

        when(paymentGateway.refund(any())).thenReturn(PaymentResult.completed(3L)); // Bank back (F6)
        refundProcessor.processPendingRefunds();

        assertThat(order(id).getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(emailsFor(id)).extracting(EmailNotification::template).containsExactly(
                EmailTemplate.ORDER_CANCELLED, EmailTemplate.REFUND_PENDING, EmailTemplate.REFUNDED);
    }

    @Test
    void cancellingUnpaidOrderNeedsNoRefund() {
        int availableBefore = available();
        long id = orderService.placeOrder(customer, mouse, 2).id(); // STOCK_RESERVED, payment not taken yet

        OrderView view = orderService.cancelOrder(customer, id);

        assertThat(view.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(view.paymentStatus()).isEqualTo(PaymentStatus.NONE);
        assertThat(available()).isEqualTo(availableBefore);
        verify(paymentGateway, never()).refund(any());
    }

    @Test
    void cannotCancelOnceDeliveryWasRequested() {
        long id = dispatchedOrder(1);

        assertThatThrownBy(() -> orderService.cancelOrder(customer, id))
                .isInstanceOf(OrderService.CancellationNotAllowedException.class);
        assertThat(status(id)).isEqualTo(OrderStatus.DELIVERY_REQUESTED);
    }

    @Test
    void cancelIsIdempotent() {
        long id = orderService.placeOrder(customer, mouse, 1).id();
        orderService.cancelOrder(customer, id);

        assertThat(orderService.cancelOrder(customer, id).status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(emailsFor(id)).hasSize(1);
    }

    // ---------- step 5: delivery status ----------

    @Test
    void fullDeliveryFinalisesStockOnRequestReceivedAndEmailsEachStage() {
        int availableBefore = available();
        int reservedBefore = reserved();
        long id = dispatchedOrder(2);
        assertThat(reserved()).isEqualTo(reservedBefore + 2);

        deliver(id, DeliveryStage.REQUEST_RECEIVED);
        assertThat(status(id)).isEqualTo(OrderStatus.REQUEST_RECEIVED);
        assertThat(reserved()).isEqualTo(reservedBefore);           // finalised: no longer reserved
        assertThat(available()).isEqualTo(availableBefore - 2);     // ...and not returned to available

        deliver(id, DeliveryStage.PICKED_UP);
        deliver(id, DeliveryStage.IN_TRANSIT);
        deliver(id, DeliveryStage.DELIVERED);

        assertThat(status(id)).isEqualTo(OrderStatus.DELIVERED);
        assertThat(emailsFor(id)).extracting(EmailNotification::template).containsExactly(
                EmailTemplate.ORDER_PICKED_UP, EmailTemplate.ORDER_IN_TRANSIT, EmailTemplate.ORDER_DELIVERED);
    }

    @Test
    void duplicateEventIsIgnored() {
        long id = dispatchedOrder(1);
        deliver(id, DeliveryStage.REQUEST_RECEIVED);
        String eventId = UUID.randomUUID().toString();

        statusHandler.applyDeliveryStatus(eventId, id, DeliveryStage.PICKED_UP);
        statusHandler.applyDeliveryStatus(eventId, id, DeliveryStage.PICKED_UP); // redelivered

        assertThat(emailsFor(id)).hasSize(1);
    }

    @Test
    void olderStatusArrivingLateIsIgnored() {
        long id = dispatchedOrder(1);
        deliver(id, DeliveryStage.REQUEST_RECEIVED);
        deliver(id, DeliveryStage.IN_TRANSIT);

        deliver(id, DeliveryStage.PICKED_UP); // late

        assertThat(status(id)).isEqualTo(OrderStatus.IN_TRANSIT);
    }

    @Test
    void lostPackageIsTerminalAndKeepsStockDeducted() {
        int availableBefore = available();
        long id = dispatchedOrder(1);
        deliver(id, DeliveryStage.REQUEST_RECEIVED);
        deliver(id, DeliveryStage.PICKED_UP);

        deliver(id, DeliveryStage.LOST);
        deliver(id, DeliveryStage.IN_TRANSIT); // nothing after LOST

        Order order = order(id);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.LOST);
        assertThat(order.getFailureReason()).isEqualTo(FailureReason.PACKAGE_LOST);
        assertThat(available()).isEqualTo(availableBefore - 1);
        assertThat(emailsFor(id)).extracting(EmailNotification::template)
                .containsExactly(EmailTemplate.ORDER_PICKED_UP, EmailTemplate.ORDER_LOST);
    }

    @Test
    void requestReceivedArrivingLateStillLeavesStockFinalised() {
        int reservedBefore = reserved();
        long id = dispatchedOrder(1);

        deliver(id, DeliveryStage.PICKED_UP);        // REQUEST_RECEIVED delayed
        deliver(id, DeliveryStage.REQUEST_RECEIVED); // arrives late, ignored

        assertThat(status(id)).isEqualTo(OrderStatus.PICKED_UP);
        assertThat(reserved()).isEqualTo(reservedBefore); // finalised exactly once
    }

    @Test
    void unknownOrderIsReportedSoTheListenerCanAckIt() {
        assertThatThrownBy(() -> deliver(999_999L, DeliveryStage.PICKED_UP))
                .isInstanceOf(DeliveryStatusHandler.UnknownOrderException.class);
    }
}
