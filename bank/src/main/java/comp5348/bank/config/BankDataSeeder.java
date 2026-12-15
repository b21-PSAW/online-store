package comp5348.bank.config;

import comp5348.bank.domain.Account;
import comp5348.bank.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** Account numbers must match the Store's seed users (CUST-001 = customer, CUST-002 = alice). */
@Component
public class BankDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(BankDataSeeder.class);

    private final AccountRepository accounts;

    public BankDataSeeder(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (accounts.count() > 0) {
            log.info("Seed data already present, skipping");
            return;
        }
        accounts.save(new Account("CUST-001", "customer", new BigDecimal("10000.00")));
        // Low balance -> easy to demo a declined payment
        accounts.save(new Account("CUST-002", "alice", new BigDecimal("100.00")));
        accounts.save(new Account("STORE-001", "Online Store", BigDecimal.ZERO.setScale(2)));
        log.info("Seeded 3 bank accounts");
    }
}
