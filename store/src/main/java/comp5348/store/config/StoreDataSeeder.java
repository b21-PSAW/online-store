package comp5348.store.config;

import comp5348.store.domain.Product;
import comp5348.store.domain.Stock;
import comp5348.store.domain.User;
import comp5348.store.domain.Warehouse;
import comp5348.store.repository.ProductRepository;
import comp5348.store.repository.StockRepository;
import comp5348.store.repository.UserRepository;
import comp5348.store.repository.WarehouseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Inserts demo data on first start (skipped if users already exist).
 * Bank account numbers must match the Bank service's seed data (CUST-001, CUST-002, STORE-001).
 */
@Component
public class StoreDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(StoreDataSeeder.class);

    private final UserRepository users;
    private final ProductRepository products;
    private final WarehouseRepository warehouses;
    private final StockRepository stock;
    private final PasswordEncoder passwordEncoder;

    public StoreDataSeeder(UserRepository users, ProductRepository products, WarehouseRepository warehouses,
                           StockRepository stock, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.products = products;
        this.warehouses = warehouses;
        this.stock = stock;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (users.count() > 0) {
            log.info("Seed data already present, skipping");
            return;
        }

        // Required by the spec: customer / COMP5348
        users.save(new User("customer", passwordEncoder.encode("COMP5348"), "customer@example.com", "CUST-001"));
        // Second user to show multi-user support
        users.save(new User("alice", passwordEncoder.encode("alice123"), "alice@example.com", "CUST-002"));

        Warehouse sydney = warehouses.save(new Warehouse("Sydney Central", "1 George St, Sydney NSW"));
        Warehouse parramatta = warehouses.save(new Warehouse("Parramatta", "10 Church St, Parramatta NSW"));
        Warehouse newcastle = warehouses.save(new Warehouse("Newcastle", "5 Hunter St, Newcastle NSW"));

        Product keyboard = products.save(new Product("Mechanical Keyboard", "Hot-swappable 75% keyboard", new BigDecimal("129.00")));
        Product mouse = products.save(new Product("Wireless Mouse", "Ergonomic wireless mouse", new BigDecimal("49.90")));
        Product monitor = products.save(new Product("27-inch Monitor", "1440p IPS monitor", new BigDecimal("399.00")));

        // Keyboard: 10 in total but no single warehouse has more than 5 -> ordering 8 needs a multi-warehouse split
        stock.save(new Stock(sydney, keyboard, 5));
        stock.save(new Stock(parramatta, keyboard, 3));
        stock.save(new Stock(newcastle, keyboard, 2));
        stock.save(new Stock(sydney, mouse, 20));
        stock.save(new Stock(newcastle, mouse, 10));
        // Monitor: only 4 in total -> easy to demo "insufficient stock"
        stock.save(new Stock(sydney, monitor, 2));
        stock.save(new Stock(parramatta, monitor, 2));

        log.info("Seeded 2 users, 3 warehouses, 3 products");
    }
}
