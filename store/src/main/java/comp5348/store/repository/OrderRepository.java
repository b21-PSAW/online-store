package comp5348.store.repository;

import comp5348.store.domain.Order;
import comp5348.store.domain.FailureReason;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {

    List<Order> findByUser_IdOrderByCreatedAtDesc(Long userId);

    /** Oldest first — used by the scheduled jobs (e.g. orders waiting for payment). */
    List<Order> findByStatusOrderByCreatedAtAsc(OrderStatus status);

    /** Orders whose cancellation window has expired: {@code findByStatusAndPaidAtBefore(PAID, now - window)}. */
    List<Order> findByStatusAndPaidAtBefore(OrderStatus status, Instant cutoff);

    /**
     * Atomic compare-and-set on status. Returns 1 if this caller won, 0 if the order was no longer in {@code from}.
     * Solves the cancel-vs-ship race: cancel does PAID→CANCELLED, the delivery sender does PAID→DELIVERY_REQUESTED;
     * exactly one of them gets 1. Must run inside a transaction.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CustomerOrder o set o.status = :to, o.updatedAt = :now, o.version = o.version + 1 "
            + "where o.id = :id and o.status = :from")
    int transitionStatus(@Param("id") Long id,
                         @Param("from") OrderStatus from,
                         @Param("to") OrderStatus to,
                         @Param("now") Instant now);

    /** Compare-and-set to PAID; also records payment status and {@code paidAt}. Returns 1 if this caller won. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CustomerOrder o set o.status = :to, o.paymentStatus = :paymentStatus, o.paidAt = :now, "
            + "o.updatedAt = :now, o.version = o.version + 1 where o.id = :id and o.status = :from")
    int updateToPaid(@Param("id") Long id,
                     @Param("from") OrderStatus from,
                     @Param("to") OrderStatus to,
                     @Param("paymentStatus") PaymentStatus paymentStatus,
                     @Param("now") Instant now);

    default int markPaidIfReserved(Long id, Instant now) {
        return updateToPaid(id, OrderStatus.STOCK_RESERVED, OrderStatus.PAID, PaymentStatus.PAID, now);
    }

    /** Compare-and-set to a failed terminal status with a reason. Returns 1 if this caller won. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CustomerOrder o set o.status = :to, o.failureReason = :reason, o.updatedAt = :now, "
            + "o.version = o.version + 1 where o.id = :id and o.status = :from")
    int failIfStatus(@Param("id") Long id,
                     @Param("from") OrderStatus from,
                     @Param("to") OrderStatus to,
                     @Param("reason") FailureReason reason,
                     @Param("now") Instant now);

    /** Orders with a given payment status, e.g. REFUND_PENDING for the refund retry job. */
    List<Order> findByPaymentStatusOrderByUpdatedAtAsc(PaymentStatus paymentStatus);

    /** Compare-and-set on payment status. Returns 1 if this caller won (so only one caller sends the email). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CustomerOrder o set o.paymentStatus = :to, o.updatedAt = :now, o.version = o.version + 1 "
            + "where o.id = :id and o.paymentStatus = :from")
    int updatePaymentStatus(@Param("id") Long id,
                            @Param("from") PaymentStatus from,
                            @Param("to") PaymentStatus to,
                            @Param("now") Instant now);
}
