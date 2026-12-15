package comp5348.bank.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    @Test
    void debitAndCredit() {
        Account a = new Account("X", "x", new BigDecimal("100.00"));
        a.debit(new BigDecimal("30.00"));
        a.credit(new BigDecimal("5.50"));
        assertThat(a.getBalance()).isEqualByComparingTo("75.50");
    }

    @Test
    void cannotOverdraw() {
        Account a = new Account("X", "x", new BigDecimal("10.00"));
        assertThatThrownBy(() -> a.debit(new BigDecimal("10.01"))).isInstanceOf(IllegalStateException.class);
        assertThat(a.getBalance()).isEqualByComparingTo("10.00");
    }
}
