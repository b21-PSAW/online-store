package comp5348.store;

import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.Product;
import comp5348.store.domain.User;
import comp5348.store.repository.OrderRepository;
import comp5348.store.repository.ProductRepository;
import comp5348.store.repository.StockRepository;
import comp5348.store.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class StoreApplicationTests {

    @Autowired UserRepository users;
    @Autowired ProductRepository products;
    @Autowired StockRepository stock;
    @Autowired OrderRepository orders;
    @Autowired PasswordEncoder passwordEncoder;

    @Test
    void contextLoads() {
    }

    @Test
    void seedsDemoCustomerWithHashedPassword() {
        User customer = users.findByUsername("customer").orElseThrow();
        assertThat(customer.getPasswordHash()).isNotEqualTo("COMP5348");
        assertThat(passwordEncoder.matches("COMP5348", customer.getPasswordHash())).isTrue();
        assertThat(customer.getBankAccountNumber()).isEqualTo("CUST-001");
    }

    @Test
    void keyboardStockIsSpreadAcrossWarehouses() {
        Product keyboard = products.findByName("Mechanical Keyboard").orElseThrow();
        var rows = stock.findByProduct_IdOrderByAvailableDesc(keyboard.getId());
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).getAvailable()).isEqualTo(5);
    }

    @Test
    @Transactional
    void statusTransitionIsCompareAndSet() {
        User customer = users.findByUsername("customer").orElseThrow();
        Product mouse = products.findByName("Wireless Mouse").orElseThrow();
        Order order = new Order(customer, mouse, 2);
        order.markPaid(Instant.now());
        order = orders.saveAndFlush(order);

        // Customer cancel wins...
        assertThat(orders.transitionStatus(order.getId(), OrderStatus.PAID, OrderStatus.CANCELLED, Instant.now()))
                .isEqualTo(1);
        // ...so the delivery sender's attempt must lose
        assertThat(orders.transitionStatus(order.getId(), OrderStatus.PAID, OrderStatus.DELIVERY_REQUESTED, Instant.now()))
                .isEqualTo(0);
        assertThat(orders.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @Transactional
    void findsPaidOrdersWhoseCancellationWindowExpired() {
        User customer = users.findByUsername("customer").orElseThrow();
        Product mouse = products.findByName("Wireless Mouse").orElseThrow();
        Instant now = Instant.now();

        Order old = new Order(customer, mouse, 1);
        old.markPaid(now.minusSeconds(60));
        Order fresh = new Order(customer, mouse, 1);
        fresh.markPaid(now);
        orders.saveAndFlush(old);
        orders.saveAndFlush(fresh);

        // 30 s window: only the order paid 60 s ago is due
        var due = orders.findByStatusAndPaidAtBefore(OrderStatus.PAID, now.minusSeconds(30));
        assertThat(due).extracting(Order::getId).contains(old.getId()).doesNotContain(fresh.getId());
    }
}
