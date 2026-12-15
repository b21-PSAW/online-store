package comp5348.store.integration.payment;

/**
 * @param outcome       see {@link PaymentOutcome}
 * @param transactionId Bank transaction id, null when UNAVAILABLE
 * @param failureReason Bank's reason when DECLINED (e.g. INSUFFICIENT_FUNDS), or a short description when UNAVAILABLE
 */
public record PaymentResult(PaymentOutcome outcome, Long transactionId, String failureReason) {

    public static PaymentResult completed(long transactionId) {
        return new PaymentResult(PaymentOutcome.COMPLETED, transactionId, null);
    }

    public static PaymentResult declined(Long transactionId, String reason) {
        return new PaymentResult(PaymentOutcome.DECLINED, transactionId, reason);
    }

    public static PaymentResult unavailable(String reason) {
        return new PaymentResult(PaymentOutcome.UNAVAILABLE, null, reason);
    }
}
