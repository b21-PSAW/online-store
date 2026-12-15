package comp5348.store;

import comp5348.store.integration.delivery.DeliveryRequestPublisher;
import comp5348.store.integration.delivery.DeliveryStatusHandler;
import comp5348.store.integration.notification.NotificationPublisher;
import comp5348.store.integration.payment.PaymentGateway;
import comp5348.store.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Each cross-owner interface must have exactly one bean. If this fails with NoUniqueBeanDefinitionException,
 * you added a real implementation but forgot to delete the stub.
 */
@SpringBootTest
class InterfaceWiringTests {

    @Autowired PaymentGateway paymentGateway;
    @Autowired DeliveryRequestPublisher deliveryRequestPublisher;
    @Autowired NotificationPublisher notificationPublisher;
    @Autowired DeliveryStatusHandler deliveryStatusHandler;
    @Autowired OrderService orderService;

    @Test
    void everyInterfaceHasExactlyOneImplementation() {
        assertThat(paymentGateway).isNotNull();
        assertThat(deliveryRequestPublisher).isNotNull();
        assertThat(notificationPublisher).isNotNull();
        assertThat(deliveryStatusHandler).isNotNull();
        assertThat(orderService).isNotNull();
    }
}
