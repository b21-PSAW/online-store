package comp5348.store.integration.payment;

import java.math.BigDecimal;

/**
 * @param orderId               used to build the idempotency key (PAYMENT-{orderId} / REFUND-{orderId})
 * @param customerAccountNumber {@code users.bank_account_number}, e.g. CUST-001
 * @param amount                order total
 */
public record PaymentRequest(long orderId, String customerAccountNumber, BigDecimal amount) {
}
