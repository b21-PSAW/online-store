package comp5348.store.service;

import java.util.List;

/**
 * Customer-facing order operations.
 * <p>
 * <b>Owner: A</b> (implements). <b>Caller: D</b> (Store REST controllers for the frontend).
 * <p>
 * D's controllers resolve the logged-in user and map exceptions to HTTP:
 * {@link InsufficientStockException} → 409, {@link CancellationNotAllowedException} → 409,
 * {@link OrderNotFoundException} → 404, {@link IllegalArgumentException} → 400.
 * Payment itself happens asynchronously after {@link #placeOrder} returns, so the returned order is usually
 * {@code STOCK_RESERVED}; the frontend polls {@link #getOrder} to see later statuses.
 */
public interface OrderService {

    /**
     * Reserves stock (possibly across several warehouses) and creates the order.
     *
     * @throws InsufficientStockException if total available stock across warehouses is less than {@code quantity}
     *                                    (no order is created)
     */
    OrderView placeOrder(long userId, long productId, int quantity);

    /**
     * Cancels the order if Store has not yet sent the delivery request (status still PAID or earlier).
     * Releases reserved stock and refunds if paid.
     *
     * @throws CancellationNotAllowedException if the delivery request has already been sent
     * @throws OrderNotFoundException          if the order doesn't exist or belongs to another user
     */
    OrderView cancelOrder(long userId, long orderId);

    /** @throws OrderNotFoundException if the order doesn't exist or belongs to another user */
    OrderView getOrder(long userId, long orderId);

    /** Newest first. */
    List<OrderView> listOrders(long userId);

    class InsufficientStockException extends RuntimeException {
        public InsufficientStockException(long productId, int requested, int available) {
            super("Insufficient stock for product " + productId + ": requested " + requested + ", available " + available);
        }
    }

    class CancellationNotAllowedException extends RuntimeException {
        public CancellationNotAllowedException(long orderId, String status) {
            super("Order " + orderId + " can no longer be cancelled (status " + status + ")");
        }
    }

    class OrderNotFoundException extends RuntimeException {
        public OrderNotFoundException(long orderId) {
            super("Order " + orderId + " not found");
        }
    }
}
