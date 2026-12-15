package comp5348.store.integration.payment;

/**
 * Store's client for the Bank service.
 * <p>
 * <b>Owner: B</b> (implements, together with the Bank service). <b>Caller: A</b> (order processing).
 * <p>
 * The implementation hides all HTTP details: it sends {@code Idempotency-Key: PAYMENT-{orderId}} /
 * {@code REFUND-{orderId}}, applies the Store-side timeout, and on timeout retries with the <b>same</b> key
 * (up to 2 times) before giving up. See docs/architecture/integration-contracts.md §2.
 * <p>
 * Never throws for Bank-side problems — every outcome is expressed in {@link PaymentResult}.
 */
public interface PaymentGateway {

    /** Transfer {@code request.amount()} from the customer's account to the Store's account. */
    PaymentResult pay(PaymentRequest request);

    /** Transfer the amount back from the Store's account to the customer's account. */
    PaymentResult refund(PaymentRequest request);
}
