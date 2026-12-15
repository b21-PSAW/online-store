package comp5348.bank;

import comp5348.bank.domain.BankTransaction;
import comp5348.bank.domain.TransactionStatus;
import comp5348.bank.domain.TransactionType;
import comp5348.bank.repository.AccountRepository;
import comp5348.bank.repository.BankTransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class BankApplicationTests {

    @Autowired AccountRepository accounts;
    @Autowired BankTransactionRepository transactions;

    @Test
    void contextLoads() {
    }

    @Test
    void seedsCustomerAndStoreAccounts() {
        assertThat(accounts.findByAccountNumber("CUST-001")).isPresent();
        assertThat(accounts.findByAccountNumber("STORE-001")).isPresent();
    }

    @Test
    @Transactional
    void idempotencyKeyIsUnique() {
        transactions.saveAndFlush(payment("PAYMENT-42"));
        assertThatThrownBy(() -> transactions.saveAndFlush(payment("PAYMENT-42")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static BankTransaction payment(String key) {
        return new BankTransaction(key, TransactionType.PAYMENT, "CUST-001", "STORE-001",
                new BigDecimal("10.00"), TransactionStatus.COMPLETED, null);
    }
}
