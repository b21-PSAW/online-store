package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;

/** Read-only order data returned to controllers / the frontend (never expose entities directly). */
public record OrderView(
        long id,
        long productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal totalAmount,
        OrderStatus status,
        PaymentStatus paymentStatus,
        FailureReason failureReason,
        boolean cancellable,
        Instant createdAt,
        Instant updatedAt) {

    /** Must be called inside a transaction (reads the lazy product). */
    public static OrderView from(Order o) {
        boolean cancellable = switch (o.getStatus()) {
            case CREATED, STOCK_RESERVED, PAID -> true;
            default -> false;
        };
        return new OrderView(o.getId(), o.getProduct().getId(), o.getProduct().getName(), o.getQuantity(),
                o.getUnitPrice(), o.getTotalAmount(), o.getStatus(), o.getPaymentStatus(), o.getFailureReason(),
                cancellable, o.getCreatedAt(), o.getUpdatedAt());
    }
}
