package comp5348.store.domain;

/** Why an order ended in CANCELLED or LOST; null for orders that have not failed. */
public enum FailureReason {
    STOCK_UNAVAILABLE,
    PAYMENT_DECLINED,
    PAYMENT_TIMEOUT,
    CUSTOMER_CANCELLED,
    PACKAGE_LOST
}
